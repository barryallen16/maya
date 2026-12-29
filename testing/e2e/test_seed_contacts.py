"""Self-tests for seed_contacts (fixture schema, tie-safe delete, whatsapp/aliases/relation rows).

No device needed: a fake Device records every `sh(...)` call and answers the two content queries
with canned output so the seeded rows and the idempotency path can be asserted.
"""
import json
import os
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)

from maya_e2e import setup  # noqa: E402

FIXTURE = os.path.join(HERE, "fixtures", "contacts.json")


class FakeDevice:
    """Answers the phones projection and raw_contacts _id queries; records every sh call."""

    def __init__(self, phones_lines=(), raw_ids=(1,), data_lines=(), account_lines=()):
        self.calls = []
        self.phones_lines = list(phones_lines)
        self.raw_ids = list(raw_ids)
        self.data_lines = list(data_lines)
        self.account_lines = list(account_lines)

    def sh(self, command):
        self.calls.append(command)
        if "content query --uri content://com.android.contacts/data/phones" in command:
            return "\n".join(self.phones_lines)
        if "content query --uri content://com.android.contacts/raw_contacts --projection _id" in command:
            return "\n".join(f"Row: 0 _id={i}" for i in self.raw_ids)
        if "content query --uri content://com.android.contacts/data --projection mimetype:data1" in command:
            return "\n".join(self.data_lines)
        if "content query --uri content://com.android.contacts/raw_contacts --projection account_type" in command:
            return "\n".join(self.account_lines)
        return ""


def write_fixture(contacts):
    f = tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8")
    json.dump({"contacts": contacts}, f)
    f.close()
    return f.name


class SeedContactsTest(unittest.TestCase):
    def setUp(self):
        self.addCleanup(lambda: [os.unlink(p) for p in self._temps if os.path.exists(p)])
        self._temps = []

    def fixture(self, contacts):
        path = write_fixture(contacts)
        self._temps.append(path)
        return path

    def inserts(self, dev):
        return [c for c in dev.calls if c.startswith("content insert")]

    def deletes(self, dev):
        return [c for c in dev.calls if c.startswith("content delete")]

    def test_fixture_parses_optional_fields_and_legacy_entries(self):
        with open(FIXTURE, encoding="utf-8") as f:
            contacts = json.load(f)["contacts"]
        by_name = {c["name"].strip(): c for c in contacts}
        legacy = contacts[0]
        self.assertEqual({"name", "number"}, set(legacy))
        self.assertIn("hasWhatsApp", by_name["Synthetic WhatsApp Contact"])
        self.assertTrue(by_name["Synthetic WhatsApp Contact"]["hasWhatsApp"])
        self.assertIn("aliases", by_name["Synthetic WhatsApp Contact"])
        self.assertIn("relation", by_name["Synthetic WhatsApp Contact"])
        self.assertEqual(2, len([c for c in contacts if c["name"] == "Synthetic Twin"]))

    def test_twin_contacts_both_inserted_and_delete_is_number_scoped(self):
        twins = [
            {"name": "Synthetic Twin", "number": "+919000000010"},
            {"name": "Synthetic Twin", "number": "+919000000011"},
        ]
        dev = FakeDevice(raw_ids=(1, 2))
        setup.seed_contacts(dev, self.fixture(twins))
        deletes = self.deletes(dev)
        self.assertEqual(2, len(deletes))
        for cmd in deletes:
            self.assertNotIn("display_name='Synthetic Twin'\"", cmd)
            self.assertTrue("data1='+919000000010'" in cmd or "data1='+919000000011'" in cmd)
            self.assertIn("SELECT raw_contact_id FROM data", cmd)
        phone_inserts = [c for c in self.inserts(dev) if "phone_v2" in c]
        self.assertEqual(2, len(phone_inserts))
        self.assertTrue(any("data1:s:'+919000000010'" in c for c in phone_inserts))
        self.assertTrue(any("data1:s:'+919000000011'" in c for c in phone_inserts))

    def test_has_whatsapp_sets_account_type_on_raw_contact(self):
        dev = FakeDevice(raw_ids=(1,))
        setup.seed_contacts(dev, self.fixture(
            [{"name": "Synthetic WhatsApp Contact", "number": "+919000000015", "hasWhatsApp": True}]))
        raw_inserts = [c for c in self.inserts(dev) if "raw_contacts" in c]
        self.assertEqual(1, len(raw_inserts))
        self.assertIn("account_type:n:com.whatsapp", raw_inserts[0])
        self.assertIn("account_name:n:WhatsApp", raw_inserts[0])

    def test_local_contact_keeps_empty_account(self):
        dev = FakeDevice(raw_ids=(1,))
        setup.seed_contacts(dev, self.fixture([{"name": "Synthetic Local", "number": "+919000000016"}]))
        raw_inserts = [c for c in self.inserts(dev) if "raw_contacts" in c]
        self.assertEqual(1, len(raw_inserts))
        self.assertIn("account_type:n: --bind account_name:n:", raw_inserts[0])

    def test_aliases_and_relation_insert_data_rows(self):
        dev = FakeDevice(raw_ids=(1,))
        setup.seed_contacts(dev, self.fixture([{
            "name": "Synthetic WhatsApp Contact", "number": "+919000000015",
            "hasWhatsApp": True, "aliases": ["SynWA", "Synthetic Nick"], "relation": "friend",
        }]))
        nick = [c for c in self.inserts(dev) if "cursor.item/nickname" in c]
        rel = [c for c in self.inserts(dev) if "cursor.item/relation" in c]
        self.assertEqual(2, len(nick))
        self.assertTrue(any("data1:s:'SynWA'" in c for c in nick))
        self.assertTrue(any("data1:s:'Synthetic Nick'" in c for c in nick))
        self.assertEqual(1, len(rel))
        self.assertIn("data1:s:'friend'", rel[0])
        for cmd in rel:
            self.assertIn("raw_contact_id:i:1", cmd)


    def test_existing_contact_converges_missing_whatsapp_and_alias_rows(self):
        dev = FakeDevice(
            phones_lines=["Row: 7 display_name=Synthetic WhatsApp Contact, data1=+919000000015, raw_contact_id=7"],
            raw_ids=(1, 7),
            data_lines=[
                "Row: 0 mimetype=vnd.android.cursor.item/name, data1=Synthetic WhatsApp Contact",
                "Row: 1 mimetype=vnd.android.cursor.item/phone_v2, data1=+919000000015",
            ],
            account_lines=["Row: 0 _id=7, account_type="],
        )
        setup.seed_contacts(dev, self.fixture([{
            "name": "Synthetic WhatsApp Contact", "number": "+919000000015",
            "hasWhatsApp": True, "aliases": ["SynWA"], "relation": "friend",
        }]))
        self.assertEqual([], self.deletes(dev))
        phone = [c for c in self.inserts(dev) if "phone_v2" in c]
        self.assertEqual([], phone, "existing contact must not be duplicated")
        nick = [c for c in self.inserts(dev) if "cursor.item/nickname" in c]
        rel = [c for c in self.inserts(dev) if "cursor.item/relation" in c]
        self.assertEqual(1, len(nick))
        self.assertTrue(any("data1:s:'SynWA'" in c for c in nick))
        self.assertEqual(1, len(rel))
        self.assertIn("data1:s:'friend'", rel[0])
        for cmd in nick + rel:
            self.assertIn("raw_contact_id:i:7", cmd)
        updates = [c for c in dev.calls if c.startswith("content update")]
        self.assertEqual(1, len(updates))
        self.assertIn("account_type:n:com.whatsapp", updates[0])
        self.assertIn("_id=7", updates[0])

    def test_converged_second_run_inserts_no_duplicate_rows(self):
        dev = FakeDevice(
            phones_lines=["Row: 7 display_name=Synthetic WhatsApp Contact, data1=+919000000015, raw_contact_id=7"],
            raw_ids=(1, 7),
            data_lines=[
                "Row: 0 mimetype=vnd.android.cursor.item/nickname, data1=SynWA",
                "Row: 1 mimetype=vnd.android.cursor.item/relation, data1=friend",
            ],
            account_lines=["Row: 0 _id=7, account_type=com.whatsapp"],
        )
        setup.seed_contacts(dev, self.fixture([{
            "name": "Synthetic WhatsApp Contact", "number": "+919000000015",
            "hasWhatsApp": True, "aliases": ["SynWA"], "relation": "friend",
        }]))
        self.assertEqual([], self.inserts(dev))
        self.assertEqual([], self.deletes(dev))
        self.assertEqual([], [c for c in dev.calls if c.startswith("content update")])

    def test_empty_raw_contact_query_raises_readable_error(self):
        dev = FakeDevice(raw_ids=())
        with self.assertRaises(Exception) as caught:
            setup.seed_contacts(dev, self.fixture([{"name": "Synthetic Local", "number": "+919000000016"}]))
        self.assertIn("raw_contact", str(caught.exception))

    def test_empty_raw_contact_query_on_convergence_path_is_noop(self):
        dev = FakeDevice(
            phones_lines=["Row: 3 display_name=Synthetic Local, data1=+919000000016, raw_contact_id=3"],
            data_lines=[],
            account_lines=[],
        )
        setup.seed_contacts(dev, self.fixture([{"name": "Synthetic Local", "number": "+919000000016"}]))
        self.assertEqual([], self.inserts(dev))
        self.assertEqual([], self.deletes(dev))

    def test_already_seeded_device_inserts_nothing(self):
        dev = FakeDevice(phones_lines=[
            "Row: 0 display_name=Synthetic Twin, data1=+919000000010, raw_contact_id=1",
            "Row: 1 display_name=Synthetic Twin, data1=+919000000011, raw_contact_id=2",
        ], raw_ids=(1, 2))
        setup.seed_contacts(dev, self.fixture([
            {"name": "Synthetic Twin", "number": "+919000000010"},
            {"name": "Synthetic Twin", "number": "+919000000011"},
        ]))
        self.assertEqual([], self.inserts(dev))
        self.assertEqual([], self.deletes(dev))


if __name__ == "__main__":
    unittest.main()
