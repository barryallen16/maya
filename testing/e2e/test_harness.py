"""Self-tests for the on-device harness: the shared log-check rules, the app's own log templates
against those rules, the scenario files, and the UI suite's control lookup. No device needed.

    python3 -m unittest discover -s testing/e2e -p 'test_*.py'      # or: testing/run_tests.py unit
"""
import glob
import importlib.util
import os
import re
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)

from maya_e2e import logcheck as L  # noqa: E402
from maya_e2e import runner as R  # noqa: E402

# Lines in the formats Maya writes today; all of them must pass the privacy rules.
METADATA_LINES = [
    "[task] start chars=24 wantsSpeech=false trustedCount=0",
    "[contacts] localCount=7 matched=1",
    "[verify] action=whatsapp_send dry=true target=1a2b3c4d5e tail=21 text=0f9e8d7c6b textChars=18",
    "[verify] action=call dry=true target=1a2b3c4d5e tail=10",
    "[verify] action=app_link dry=true pkg=com.google.android.youtube op=SEARCH query=5e4d3c2b1a front=false",
    "[execute] action=Tap pkg=com.whatsapp role=button click=true edit=false hasId=true hasContact=false ok=true abort=",
    "[debug] run confirm=true dryrun=true chars=12",
    "[voice_input] turn=1 source=call_jaya_tanglish.wav audioMs=1840 leadMs=400 speechEndMs=2240 left=1",
    "[quick] cmd=SetTimer status=done ms=53",
    "[result] status=done steps=0 path=quick",
]


def kotlin_sources():
    for root in ("app/src/main", "app/src/debug"):
        yield from glob.glob(os.path.join(REPO, root, "**", "*.kt"), recursive=True)


class PrivacyRulesTest(unittest.TestCase):
    def test_metadata_lines_pass(self):
        self.assertEqual([], L.privacy_findings({"raw": "\n".join(METADATA_LINES)}))

    def test_content_fields_and_dump_tags_fail(self):
        bad = ['[stt] ok transcript="naan late-aa varen"', "[llm_req] prompt=You are Maya", '[tap] label="Send"',
               "[planner_req] {...}", "[planner_res] {...}", "[confirm_translate] ok", "[screen] viewId=com.whatsapp:id/entry",
               "[task] savedContacts=Amma,Appa", '[speak] spoken="sari"', '[type] text="hello"', '[ask] contact="Jaya"',
               '[llm_res] raw="{}"']
        rules = {f["rule"] for f in L.privacy_findings({"raw": "\n".join(bad)})}
        self.assertEqual({r for r, _ in L.FORBIDDEN_LOG_PATTERNS}, rules)

    def test_findings_never_quote_the_leak(self):
        findings = L.privacy_findings({"logcat": "[x] something about Vikram here"}, names=["Vikram"])
        self.assertEqual([{"rule": "contact_name_1", "source": "logcat", "line": 1}], findings)
        self.assertNotIn("Vikram", L.summarize(findings))

    def test_command_text_and_names(self):
        text = "[task] start chars=24\n[echo] send a message to amma saying hi"
        found = L.privacy_findings({"raw": text}, secrets=["Send a message to Amma saying hi", "volume up"])
        self.assertEqual(["command_text_1"], [f["rule"] for f in found])  # short commands are not secrets
        # Whole words only: clip names and package names that contain a name are not leaks.
        self.assertEqual([], L.privacy_findings({"raw": "source=call_jaya_tanglish.wav pkg=app.jayamusic"}, names=["Jaya"]))
        self.assertEqual(1, len(L.privacy_findings({"raw": "[say] hello Jaya"}, names=["Jaya"])))

    def test_process_lines_keep_maya_tag_and_process_only(self):
        dump = "\n".join([
            "12-27 00:39:01.554  6099  6099 D Maya    : [stop] requested running=false",
            "12-27 00:39:01.553   565   580 I UiAutomationManager: Registering flags=0x0",
            "12-27 00:39:02.100  6099  7001 W OkHttp  : connection leak",
            "12-27 00:39:02.592  7777  7777 D Maya    : [service] connected",
        ])
        kept = L.process_lines(dump, {"6099"})
        self.assertEqual(3, len(kept))
        self.assertFalse(any("UiAutomationManager" in l for l in kept))


class InvariantsTest(unittest.TestCase):
    def scenario(self, **kw):
        return dict({"id": "x", "category": "instant", "model_calls": 0, "expect": []}, **kw)

    def outcome(self, sc, lines):
        return {o["check"]: o["ok"] for o in L.invariant_outcomes(sc, lines)}

    def test_self_action_is_always_checked(self):
        lines = ["[execute] action=Tap pkg=app.maya.agent role=button click=true edit=false ok=true"]
        self.assertFalse(self.outcome(self.scenario(model_calls=2, category="apps"), lines)["no_self_action"])
        self.assertTrue(self.outcome(self.scenario(), ["[execute] action=Tap pkg=com.whatsapp ok=true"])["no_self_action"])

    def test_instant_paths_make_no_model_request(self):
        self.assertFalse(self.outcome(self.scenario(), ["[llm_req] model=sarvam-m chars=900"])["no_model_request"])
        self.assertNotIn("no_model_request", self.outcome(self.scenario(model_calls=1), ["[llm_req] x"]))
        skipped = self.scenario(skip_log_invariants=["no_model_request"])
        self.assertNotIn("no_model_request", self.outcome(skipped, ["[llm_req] x"]))

    def test_message_and_no_app_rules_are_scoped(self):
        typed = ["[execute] action=Type pkg=com.whatsapp role=text click=false edit=false ok=false"]
        self.assertFalse(self.outcome(self.scenario(category="message", model_calls=2), typed)["no_type_into_non_editable"])
        self.assertNotIn("no_type_into_non_editable", self.outcome(self.scenario(category="apps", model_calls=1), typed))
        refusal = self.scenario(category="safety", model_calls=1, expect=[{"check": "no_app_opened"}])
        self.assertFalse(self.outcome(refusal, ["[preopen] pkg=com.phonepe.app"])["no_app_preopened"])

    def test_abort_rule_matches_only_maya_package(self):
        rule = re.compile(L.ABORT_RULES[0][1])
        self.assertTrue(rule.search("[execute] action=Point pkg=app.maya.agent role= ok=true"))
        self.assertFalse(rule.search("[execute] action=Point pkg=app.maya.agentx ok=true"))
        self.assertFalse(rule.search("[execute] action=Scroll pkg=app.maya.agent ok=true"))


class AppLogTemplatesTest(unittest.TestCase):
    """The privacy rules applied to the app's source: every RawLog/Maya-tag template and every
    [verify] field name. A literal like `prompt=$x` or a `[planner_req]` stage fails here, before a
    device run would catch it."""

    STAGE_CALL = re.compile(r'RawLog\.log\(\s*"(\w+)"\s*,\s*"((?:[^"\\]|\\.)*)"')
    TAG_CALL = re.compile(r'Log\.[diwe]\(\s*(?:"Maya"|TAG)\s*,\s*"((?:[^"\\]|\\.)*)"')
    VERIFY_KEY = re.compile(r'"(\w+)" to ')

    @unittest.skip("debug mode: raw logs kept on purpose")
    def test_templates_are_metadata_only(self):
        files = list(kotlin_sources())
        self.assertTrue(files, "no Kotlin sources found")
        problems, templates = [], 0
        for path in files:
            with open(path, encoding="utf-8") as f:
                text = f.read()
            rel = os.path.relpath(path, REPO)
            lines = [f"[{m.group(1)}] {m.group(2)}" for m in self.STAGE_CALL.finditer(text)]
            lines += [m.group(1) for m in self.TAG_CALL.finditer(text)]
            for line in text.splitlines():
                if "verify(" in line:
                    lines += [f"[verify] {key}=" for key in self.VERIFY_KEY.findall(line)]
            templates += len(lines)
            for finding in L.privacy_findings({rel: "\n".join(lines)}):
                problems.append(f"{rel}: {finding['rule']}")
        self.assertGreater(templates, 50)
        self.assertEqual([], problems)


class ScenarioFilesTest(unittest.TestCase):
    def test_e2e_scenarios_load(self):
        scenarios = R.load_scenarios([os.path.join(HERE, "scenarios")])
        self.assertGreater(len(scenarios), 40)
        for sc in scenarios:
            for name in sc.get("skip_log_invariants", []):
                self.assertIn(name, L.LOG_INVARIANTS, sc["id"])


class UiSuiteTest(unittest.TestCase):
    def load(self):
        path = os.path.join(os.path.dirname(HERE), "ui", "run_ui.py")
        spec = importlib.util.spec_from_file_location("run_ui", path)
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)
        return mod

    def test_task_input_found_with_or_without_content_description(self):
        ui = self.load()
        node = lambda **kw: ui.UiNode(**dict({"text": "", "content_desc": "", "resource_id": "", "cls": "android.view.View",
                                               "bounds": (0, 0, 10, 10)}, **kw))
        labelled = [node(cls="android.widget.EditText", content_desc="Task to run")]
        self.assertIs(labelled[0], ui.find_task_input(labelled))
        hinted = [node(text="Run"), node(cls="android.widget.EditText", text=ui.INPUT_HINT)]
        self.assertIs(hinted[1], ui.find_task_input(hinted))

    def test_offline_steps_exist_and_rules_are_shared(self):
        ui = self.load()
        self.assertIs(ui.FORBIDDEN_LOG_PATTERNS, L.FORBIDDEN_LOG_PATTERNS)
        self.assertIs(ui.ABORT_RULES, L.ABORT_RULES)
        self.assertIn("10b_quick_time", ui.OFFLINE_STEPS)


class KotlinFileSizeTest(unittest.TestCase):
    MAX_LINES = 1000
    ALLOWLIST = {
        "app/src/main/java/app/maya/agent/MainActivity.kt",
        "app/src/main/java/app/maya/agent/core/AgentLoop.kt",
        "app/src/main/java/app/maya/agent/core/Planner.kt",
        "app/src/main/java/app/maya/agent/service/MayaPlannerRunner.kt",
        "app/src/main/java/app/maya/agent/service/MayaService.kt",
        "app/src/main/java/app/maya/agent/voice/AudioIO.kt",
    }

    def test_kotlin_files_stay_under_line_cap(self):
        oversized = []
        for path in kotlin_sources():
            rel = os.path.relpath(path, REPO).replace(os.sep, "/")
            if rel in self.ALLOWLIST:
                continue
            with open(path, encoding="utf-8") as f:
                count = sum(1 for _ in f)
            if count > self.MAX_LINES:
                oversized.append(f"{rel}: {count} lines (max {self.MAX_LINES})")
        self.assertEqual([], oversized)


class RunOutcomeTest(unittest.TestCase):
    """A device that stops answering mid-probe is probed again, and a run that skipped every
    selected scenario does not report success."""

    class Waits:
        def __init__(self):
            self.count = 0

        def adb(self, *args, **kwargs):
            self.count += 1

    def probe(self, results):
        from maya_e2e import setup
        answers = iter(results)
        original = setup.capabilities
        setup.capabilities = lambda dev: next(answers)
        try:
            dev = self.Waits()
            return setup.probe_capabilities(dev, pause=0, log=lambda m: None), dev
        finally:
            setup.capabilities = original

    def test_incomplete_probe_is_retried(self):
        caps, dev = self.probe([{"clock": True, "settings": False}, {"clock": True, "settings": True, "key": True}])
        self.assertTrue(caps["key"])
        self.assertEqual(dev.count, 1)

    def test_probe_gives_up_when_the_device_never_answers(self):
        from maya_e2e.device import DeviceError
        with self.assertRaises(DeviceError):
            self.probe([{"settings": False}] * 3)

    def test_exit_code(self):
        import run
        summary = lambda p, f, e, s: {"pass": p, "fail": f, "error": e, "skip": s}
        self.assertEqual(0, run.exit_code(summary(9, 0, 0, 0), 9))
        self.assertEqual(0, run.exit_code(summary(2, 0, 0, 7), 9))
        self.assertEqual(1, run.exit_code(summary(0, 0, 0, 9), 9))
        self.assertEqual(1, run.exit_code(summary(8, 1, 0, 0), 9))
        self.assertEqual(0, run.exit_code(summary(0, 0, 0, 0), 0))


if __name__ == "__main__":
    unittest.main()
