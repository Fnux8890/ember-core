"""Build the Java 21 agent and compare stock and optimized JVMs."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "build"
LIBS = OUT / "lib"
JAR = OUT / "ember-core.jar"
ASM = {
    "asm": "876eab6a83daecad5ca67eb9fcabb063c97b5aeb8cf1fca7a989ecde17522051",
    "asm-tree": "14b7880cb7c85eed101e2710432fc3ffb83275532a6a894dc4c4095d49ad59f1",
}
BUS_HASH = "705e24f37752809499a5cd0c7dd31eaabf3d933c5d3b2060168e94e9ef62593a"
AGENT_FILES = ("Agent", "GraphFingerprint", "GraphPatch", "ListenerPatch")


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def tool(name):
    if os.environ.get("JAVA_HOME"):
        executable = name + (".exe" if os.name == "nt" else "")
        return str(Path(os.environ["JAVA_HOME"]) / "bin" / executable)
    path = shutil.which(name)
    require(path, f"Missing {name}. Set JAVA_HOME to a complete JDK 21.")
    return path


def run(cmd, capture=False):
    result = subprocess.run([str(s) for s in cmd], cwd=ROOT, text=True, capture_output=capture)
    if result.returncode:
        if capture:
            print(result.stdout, result.stderr, file=sys.stderr)
        raise RuntimeError(f"{cmd[0]} exited with {result.returncode}")
    return result


def dependencies():
    LIBS.mkdir(parents=True, exist_ok=True)
    libraries = []
    for name, digest in ASM.items():
        filename = f"{name}-9.8.jar"
        dest = LIBS / filename
        if dest.exists():
            data = dest.read_bytes()
        elif os.environ.get("EMBER_ASM_DIR"):
            local = Path(os.environ["EMBER_ASM_DIR"])
            source = local / filename
            if not source.exists():
                source = local / name / "9.8" / filename
            data = source.read_bytes()
        else:
            url = f"https://repo.maven.apache.org/maven2/org/ow2/asm/{name}/9.8/{filename}"
            with urllib.request.urlopen(url, timeout=30) as response:
                data = response.read()
        require(hashlib.sha256(data).hexdigest() == digest, f"Unexpected SHA-256 for {filename}")
        if not dest.exists():
            dest.write_bytes(data)
        libraries.append(str(dest))
    return os.pathsep.join(libraries)


def build():
    libs = dependencies()
    with tempfile.TemporaryDirectory(dir=OUT) as tmp:
        sources = [ROOT / "src" / "ember" / "core" / (f + ".java") for f in AGENT_FILES]
        run([tool("javac"), "--release", "21", "-cp", libs, "-d", tmp, *sources])
        manifest = Path(tmp) / "manifest.txt"
        manifest.write_text("Premain-Class: ember.core.Agent\nCan-Retransform-Classes: true\n\n",
                            encoding="ascii")
        run([tool("jar"), "--create", "--file", JAR, "--manifest", manifest, "-C", tmp, "ember"])
    return libs


def test(args, libs):
    java = args.java or tool("java")
    with tempfile.TemporaryDirectory(dir=OUT) as tmp:
        run([tool("javac"), "--release", "21", "-d", tmp, "-cp", libs,
             "tests/GraphTests.java", "tests/GuardTests.java"])
        run([java, "-cp", os.pathsep.join([tmp, libs]), "GuardTests", JAR])

        def graph(label, agent=None):
            cmd = [java, "-Xverify:all"]
            if agent:
                cmd.append("-javaagent:" + str(agent))
            result = run([*cmd, "-cp", tmp, "GraphTests", args.count], capture=True)
            print(label, result.stderr.strip())
            rows = [line.split() for line in result.stdout.splitlines()]
            require(len(rows) == 28 and all(len(r) == 3 for r in rows), "Incomplete graph output")
            print("  First resolveAndBind call (ms)", rows[0][2])
            return [r[:2] for r in rows], result.stderr

        baseline, _ = graph("Stock")
        active, status = graph("Resolver", str(JAR) + "=resolver")
        require(active == baseline, "Changed read graph or error outcome")
        require("[Ember Core] Resolver active" in status, "Resolver was not exercised")
        off, status = graph("Unknown option", str(JAR) + "=typo")
        require("Inactive." in status and off == baseline, "Unexpected option test failed")
        isolated = Path(tmp) / "isolated.jar"
        shutil.copyfile(JAR, isolated)
        fallback, status = graph("Missing libraries", str(isolated) + "=resolver")
        require("Skipping java/lang/module/Resolver" in status and fallback == baseline,
                "Missing-library fallback failed")
        print("PASS 28 graph and failure cases, option guard and library fallback")
        if args.bus:
            bus = args.bus.resolve()
            require(hashlib.sha256(bus.read_bytes()).hexdigest() == BUS_HASH, "Expected bus 8.0.5")
            cp = os.pathsep.join([tmp, str(bus), libs])
            run([tool("javac"), "--release", "21", "-cp", cp, "-d", tmp, "tests/FactoryStudy.java"])
            for state in (False, True):
                options = [f"-javaagent:{JAR}=resolver,dispatch"] if state else []
                run([java, "-Xverify:all", *options, "-cp", cp,
                     "net.neoforged.bus.FactoryStudy", str(state).lower(), args.count])
            print("PASS actual bus 8.0.5 differential test")
        else:
            print("SKIP actual bus 8.0.5 integration (provide --bus PATH)")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["build", "test"])
    parser.add_argument("--bus", type=Path, help="Local NeoForge bus 8.0.5 JAR")
    parser.add_argument("--java", help="Alternative Java 21 runtime to test")
    parser.add_argument("--count", type=int, default=128, help="Number of synthetic automatic modules")
    args = parser.parse_args()
    require(2 <= args.count <= 1000, "Use a count from 2 through 1000")
    libs = build()
    if args.action == "test":
        test(args, libs)


if __name__ == "__main__":
    main()
