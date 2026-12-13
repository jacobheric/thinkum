import json
import unittest
from unittest.mock import patch

import compare


class ComparisonTest(unittest.TestCase):
    def setUp(self):
        self.prompts = [["correct", "answer"], ["secret", "target"]]
        self.run = {
            "source": "exercise", "schema": 1, "notes": "private",
            "sentences": [
                [{"path": [12345, 98765], "choices": [["his", 1, 3], ["this", 1.2, 2]]},
                 {"choices": [["works", 3, 1]]}],
                [{"tap": "a", "choices": []}, {"choices": []}],
            ],
        }
        self.rows = compare.clean(self.run, self.prompts, False)

    def test_prefix_has_no_later_swipes_or_answers(self):
        for column in [0, 1, None]:
            request = compare.request_for(self.rows, column)
            self.assertFalse(request["store"])
            data = request["input"]
            for hidden in ("correct", "answer", "target", "secret", "private", "path", "98765"):
                self.assertNotIn(hidden, data)
            group = json.loads(data)["0"]
            if column == 0:
                self.assertEqual("", group["prefix"])
                self.assertNotIn("works", data)
                self.assertEqual([["his", 0, 1], ["this", .2, 0]], group["m0w0"])
            if column == 1:
                self.assertEqual("his", group["prefix"])
                self.assertNotIn("this", data)
            if column is None:
                self.assertEqual({"m0w0", "m0w1"}, group.keys())

    def test_offsets_use_staggered_key_centers_and_skip_taps(self):
        run = {"sentences": [[{"path": [750, 250, 6200, 1500, 7000, 2500]}, {"path": []}]]}
        self.assertEqual([[.25, -.25, 0, 0]], compare.offsets(run, [["queen", "tap"]]))

    def test_demo_and_untrusted_inputs(self):
        with self.assertRaises(ValueError):
            compare.clean(self.run, self.prompts, True)
        with self.assertRaises(ValueError):
            compare.clean(self.run, self.prompts[:1], False)
        for entry in [["has spaces", 1, 0], ["word", float("nan"), 0], ["word", 1, "extra"]]:
            self.run["sentences"][0][0]["choices"] = [entry]
            with self.assertRaises(ValueError):
                compare.clean(self.run, self.prompts, False)

    @patch("compare.HTTPSConnection")
    def test_indices_are_constrained_and_empty_rows_count_as_misses(self, connection):
        response = connection.return_value.getresponse.return_value
        response.status = 200
        for result in ({"m0w0": 1, "m0w1": 0, "m1w0": 0}, {"m0w0": 2}, {"m0w0": 0, "m0w1": 4, "m1w0": 0}):
            response.read.return_value = json.dumps({
                "status": "completed",
                "output": [{"content": [{"type": "output_text", "text": json.dumps(result)}]}],
                "usage": {"input_tokens": 80, "output_tokens": 30},
            })
            if result["m0w0"] == 1:
                self.assertEqual(["this", "works", "a", ""], compare.rerank(self.rows, [None], "dummy"))
            else:
                with self.assertRaises(ValueError):
                    compare.rerank(self.rows, [None], "dummy")


if __name__ == "__main__":
    unittest.main()
