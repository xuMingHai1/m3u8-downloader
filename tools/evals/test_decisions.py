# SPDX-License-Identifier: GPL-3.0-or-later
import tempfile
import unittest

from inspect_ai import eval as inspect_eval, eval_set
from inspect_ai.model import ModelOutput, get_model

from decisions import decisions


class DecisionTest(unittest.TestCase):
    def test_scoring(self):
        with tempfile.TemporaryDirectory() as directory:
            outputs = [ModelOutput.from_content("mockllm/test", answer) for answer in "CABBA"]
            for name, replies, expected in [("test", outputs, 1.0), ("wrong", outputs[:1] * 5, 0.2)]:
                model = get_model(f"mockllm/{name}", custom_outputs=replies)
                log, = inspect_eval(decisions(), model=model, log_dir=directory, max_samples=1, display="none")
                self.assertEqual(log.status, "success")
                self.assertEqual(log.results.scores[0].metrics["accuracy"].value, expected)

    def test_resume_completed_eval(self):
        with tempfile.TemporaryDirectory() as directory:
            ids = []
            for _ in range(2):
                success, logs = eval_set(
                    "tools/evals/decisions.py", model="mockllm/model", log_dir=directory,
                    retry_attempts=1, display="none",
                )
                self.assertTrue(success)
                ids.append(logs[0].eval.eval_id)
            self.assertEqual(ids[0], ids[1])
