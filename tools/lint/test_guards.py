#!/usr/bin/env python3
"""Proof that each tools/lint guard fails on a planted violation (base design §11.1 K0.2)."""
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import arch_android_guard
import arch_version_label_guard
import comments_guard
import deps_guard
import pii_guard
import priv1_guard
import size_guard
import speaker_literal_guard


def write(base, rel, text):
    path = os.path.join(base, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)


class DepsGuardTest(unittest.TestCase):
    def test_external_dependency_fails(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/evil/build.gradle.kts", 'dependencies {\n    implementation("com.example:evil:1.0")\n}\n')
            self.assertTrue(deps_guard.findings(base))

    def test_allowed_and_project_dependencies_pass(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/ok/build.gradle.kts",
                  'dependencies {\n    implementation(project(":core:contracts"))\n'
                  '    testImplementation("junit:junit:4.13.2")\n}\n')
            write(base, "app/build.gradle.kts", 'dependencies {\n    testImplementation("org.json:json:20240303")\n}\n')
            self.assertEqual([], deps_guard.findings(base))

    def test_org_json_outside_app_fails(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/evil/build.gradle.kts", 'dependencies {\n    implementation("org.json:json:20240303")\n}\n')
            self.assertTrue(deps_guard.findings(base))


class SizeGuardTest(unittest.TestCase):
    def test_file_over_cap_fails(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/foo/Big.kt", "".join(f"val x{i} = {i}\n" for i in range(1001)))
            self.assertTrue(size_guard.findings(base))

    def test_file_at_cap_passes_and_legacy_app_is_excluded(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/foo/Ok.kt", "line\n" * 1000)
            write(base, "app/src/Legacy.kt", "line\n" * 1500)
            self.assertEqual([], size_guard.findings(base))

    def test_generated_and_build_dirs_are_ignored(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/foo/build/Mid.kt", "line\n" * 1500)
            write(base, "core/foo/src/main/generated/Mid.kt", "line\n" * 1500)
            self.assertEqual([], size_guard.findings(base))


class ArchAndroidGuardTest(unittest.TestCase):
    def test_android_import_in_core_fails(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/foo/A.kt", "import android.content.Context\n")
            self.assertTrue(arch_android_guard.findings(base))

    def test_platform_android_import_and_clean_core_pass(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "platform/screen/A.kt", "import android.content.Context\n")
            write(base, "core/foo/B.kt", "import app.maya.contracts.Core\n")
            self.assertEqual([], arch_android_guard.findings(base))


class ArchVersionLabelGuardTest(unittest.TestCase):
    def test_version_label_in_identifier_fails(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/foo/A.kt", "val modelV2 = 1\n")
            self.assertTrue(arch_version_label_guard.findings(base))

    def test_version_label_in_file_name_fails(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/foo/ModelV2.kt", "val model = 1\n")
            self.assertTrue(arch_version_label_guard.findings(base))

    def test_external_ids_file_and_allowlist_pass(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/sarvam/ExternalIds.kt", 'val model = "saaras:v2.5"\n')
            write(base, "tools/lint/external_ids.txt", "# external ids\nsaaras:v2.5\n")
            write(base, "platform/audio/A.kt", 'val endpoint = "saaras:v2.5"\n')
            write(base, "platform/audio/B.kt", "val promptId = 1\n")
            self.assertEqual([], arch_version_label_guard.findings(base))

    def test_allowlist_does_not_hide_other_labels(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "tools/lint/external_ids.txt", "saaras:v2.5\n")
            write(base, "platform/audio/A.kt", 'val model = "other:v2"\n')
            self.assertTrue(arch_version_label_guard.findings(base))


class Priv1GuardTest(unittest.TestCase):
    def test_forbidden_telemetry_field_type_fails(self):
        good = [{"event": "STATE_HIT", "fields": {"modelHash": "hash"}, "owner": "core:flow"}]
        bad = [{"event": "STATE_HIT", "fields": {"text": "string"}, "owner": "core:flow"}]
        self.assertEqual([], priv1_guard.telemetry_findings(good))
        self.assertTrue(priv1_guard.telemetry_findings(bad))

    def test_interpolated_log_calls_fail(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/foo/A.kt", 'Log.d("Maya", "heard $text")\nRawLog.write("x=$value")\n')
            self.assertTrue(priv1_guard.log_findings(base))

    def test_metadata_only_log_call_passes(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/foo/A.kt", 'Log.d("Maya", "count=1")\n')
            self.assertEqual([], priv1_guard.log_findings(base))


class PiiGuardTest(unittest.TestCase):
    def test_synthetic_allowed_number_passes_and_unlisted_number_fails(self):
        ranges, patterns = pii_guard.load_allow()
        self.assertEqual([], pii_guard.scan_text("+919000000001", ranges, patterns))
        bad = "+91" + "9812" + "345678"
        self.assertTrue(pii_guard.scan_text(bad, ranges, patterns))

    def test_email_and_private_token_fail(self):
        ranges, patterns = pii_guard.load_allow()
        email = "user" + "@" + "example" + "." + "com"
        self.assertTrue(pii_guard.scan_text(email, ranges, patterns))
        token = "guru" + "baravi" + "kkram"
        self.assertTrue(pii_guard.scan_text(token, ranges, patterns))

    def test_scan_walks_files_outside_legacy_exclusions(self):
        with tempfile.TemporaryDirectory() as base:
            bad = "+91" + "9812" + "345678"
            write(base, "core/foo/A.kt", f"val phone = {bad}\n")
            self.assertTrue(pii_guard.findings(base))


class SpeakerLiteralGuardTest(unittest.TestCase):
    def test_literal_passed_to_speaker_or_overlay_fails(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/flow/A.kt", 'speaker.say("hello")\noverlayPort.showCard("hello")\n')
            self.assertTrue(speaker_literal_guard.findings(base))

    def test_phrase_renderer_and_legacy_app_pass(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/speech/PhraseTable.kt", 'speaker.say("hello")\n')
            write(base, "app/src/Foo.kt", 'speaker.say("hello")\n')
            self.assertEqual([], speaker_literal_guard.findings(base))

    def test_phrase_id_call_passes(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/flow/A.kt", "speaker.say(PhraseId.ASK_CONFIRM)\nval text = \"hi\"\n")
            self.assertEqual([], speaker_literal_guard.findings(base))


class CommentsGuardTest(unittest.TestCase):
    def test_kotlin_and_python_comments_fail(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/foo/A.kt", "val x = 1 // nope\n")
            write(base, "core/foo/B.kt", "/* block */\nval y = 2\n")
            write(base, "tools/foo/a.py", "x = 1 # nope\n")
            found = comments_guard.findings(base)
            self.assertEqual(3, len(found))

    def test_strings_urls_and_shebangs_pass(self):
        with tempfile.TemporaryDirectory() as base:
            write(base, "core/foo/A.kt", 'val url = "https://example.com//x"\nval raw = """/* ok */ // ok"""\n')
            write(base, "tools/foo/a.py", '#!/usr/bin/env python3\nurl = "https://example.com/#x"\n')
            self.assertEqual([], comments_guard.findings(base))


if __name__ == "__main__":
    unittest.main()
