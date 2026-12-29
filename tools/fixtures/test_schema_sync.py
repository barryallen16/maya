import os
import re
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import lint_selectors

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
LOADER_KT = os.path.join(
    REPO_ROOT,
    "core", "appmodels", "src", "main", "kotlin", "app", "maya", "appmodels", "AppModelLoader.kt",
)


def parse_kotlin_set(path, name):
    with open(path, encoding="utf-8") as handle:
        text = handle.read()
    match = re.search(rf"val\s+{re.escape(name)}\s*=\s*setOf\((.*?)\)", text, re.S)
    if not match:
        raise AssertionError(f"could not find setOf for {name} in {path}")
    return frozenset(re.findall(r'"([^"]+)"', match.group(1)))


class SchemaSyncTest(unittest.TestCase):
    def test_step_ops_match_app_model_loader(self):
        kotlin_ops = parse_kotlin_set(LOADER_KT, "STEP_OPS")
        self.assertEqual(
            kotlin_ops,
            lint_selectors._STEP_OPS,
            f"STEP_OPS drift: only_in_kt={sorted(kotlin_ops - lint_selectors._STEP_OPS)} "
            f"only_in_lint={sorted(lint_selectors._STEP_OPS - kotlin_ops)}",
        )


if __name__ == "__main__":
    unittest.main()
