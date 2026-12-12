# Measuring a launch to the menu

The research target is a repeatable launch under 60 seconds for a large modpack. This is a goal. There is no demonstrated sub-minute result for this project.

1. Make a separate instance. Keep Java, RAM, mod versions, resource packs, shader settings and other running applications consistent. Exclude world loads. Use one change per experiment.
2. Define both timing boundaries in advance. For example, use the same ModernFix startup marker in every run and separately note when the title screen first responds. Record the first launch after a reboot separately from warm launches.
3. Alternate which configuration goes first across consecutive pairs. Use a fresh game process for every measurement. Record at least three pairs, preferably more. Keep failures and observations in your report. If a launch fails, treat that as a regression and investigate before comparing speed.
4. Save the durations locally as a two-column CSV named `runs.csv`. Use the header `control_s,trial_s` with one complete pair per line in seconds. Keep control in the first column even if the trial ran first.
5. From the repository root, run `python benchmarks/compare.py runs.csv`. The script reports both medians, the trial range, the median within-pair saving and the number of trials strictly below the target. A positive saving means the trial was faster. The median of differences can differ from the difference of medians.
6. Include the commit and the exact options that actually activated. Check for missing mods and new errors. For work postponed until first use, time that first use too. When monitoring desktop responsiveness, use the same recorder in both conditions.

The script processes supplied measurements only. It never launches the game, inspects accounts, uploads logs or infers statistical significance.

## Next experiments

- Separate registry callbacks from the work each callback performs. Compare actual registration order and contents before treating shorter time as an improvement.
- Measure each resource loader's preparation, waiting and apply phases. Caching must account for pack priority, mutable providers and reloads.
- Evaluate scoped font-map decoding, Mixin opcode names and repeated shape construction with version checks and independent output comparisons before adding them to the agent.
- Compare Java and native paths end to end, including any copying. A faster kernel alone may not reduce total startup time.
