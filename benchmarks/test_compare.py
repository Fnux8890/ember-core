import io
import unittest
from compare import read, summarize


class Comparison(unittest.TestCase):
    def test_paired_difference_and_strict_threshold(self):
        r = read(io.StringIO("control_s,trial_s\n66,60\n100,59\n60,80\n"), 60)
        self.assertEqual((r["under"], r["faster"], r["saving"]), (1, 2, 6))

    def test_median_of_differences(self):
        r = summarize([(100, 110), (110, 30), (80, 90)])
        self.assertEqual(r["saving"], -10)

    def test_invalid_times(self):
        for row in [[""], [0, 2], [1, -2], [float("inf"), 1], [1, "NaN"], [1, "failed"]]:
            with self.assertRaises(ValueError):
                summarize([row] * 3)

    def test_partial_data(self):
        with self.assertRaises(ValueError):
            summarize([(10, 9), (8, 7)])
        with self.assertRaises(ValueError):
            read(io.StringIO("trial_s,control_s\n"), 60)


if __name__ == "__main__":
    unittest.main()
