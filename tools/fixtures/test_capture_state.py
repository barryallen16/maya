import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import capture_state

SAMPLE_XML = """<hierarchy rotation="0">
  <node package="com.example.app" class="android.widget.Button" text="Details" content-desc="" resource-id="com.example.app:id/btn_details" clickable="true" editable="false" scrollable="false" checkable="false" bounds="[100,200][300,280]" />
  <node package="com.example.app" class="android.widget.Button" text="Pay Now" content-desc="" resource-id="com.example.app:id/btn_pay" clickable="true" editable="false" scrollable="false" checkable="false" bounds="[100,300][300,380]" />
  <node package="com.example.app" class="android.widget.Button" text="Book Ride" content-desc="" resource-id="com.example.app:id/btn_book" clickable="true" editable="false" scrollable="false" checkable="false" bounds="[100,400][300,480]" />
  <node package="com.other.app" class="android.widget.Button" text="Other" content-desc="" resource-id="com.other.app:id/other" clickable="true" editable="false" scrollable="false" checkable="false" bounds="[100,500][300,580]" />
  <node package="com.example.app" class="android.widget.EditText" text="hello" content-desc="" resource-id="com.example.app:id/input_box" clickable="true" editable="false" scrollable="false" checkable="false" bounds="[100,600][500,680]" />
</hierarchy>"""


class CaptureStateTest(unittest.TestCase):
    def test_structural_hash_ignores_dynamic_text(self):
        changed_text = SAMPLE_XML.replace("hello", "world").replace("Details", "Info")
        self.assertEqual(
            capture_state.structural_hash(SAMPLE_XML, "com.example.app"),
            capture_state.structural_hash(changed_text, "com.example.app"),
        )

    def test_extract_probe_targets_skips_unsafe_and_other_packages(self):
        targets = capture_state.extract_probe_targets(SAMPLE_XML, "com.example.app")
        labels = [t["label"] for t in targets]
        self.assertEqual(["Details", "hello"], labels)
        self.assertEqual((200, 240), (targets[0]["x"], targets[0]["y"]))

    def test_inspect_xml_flags_non_editable_input(self):
        info = capture_state.inspect_xml(SAMPLE_XML, "com.example.app")
        self.assertEqual(1, info["nonEditableInputs"])
        self.assertFalse(info["lockscreen"])

    def test_inspect_probe_json_matches_structural_hash_and_flags(self):
        payload = (
            '{"nodes":['
            '{"pkg":"com.example.app","cls":"android.widget.EditText","viewId":"com.example.app:id/in","text":"a","desc":"","clickable":true,"editable":false,"scrollable":false,"checkable":false}'
            ']}'
        )
        changed = payload.replace('"a"', '"different text"')
        info = capture_state.inspect_payload(payload, source="probe", target_pkg="com.example.app")
        self.assertEqual(1, info["nonEditableInputs"])
        self.assertEqual(
            info["structuralHash"],
            capture_state.structural_hash_json(changed, "com.example.app"),
        )


if __name__ == "__main__":
    unittest.main()
