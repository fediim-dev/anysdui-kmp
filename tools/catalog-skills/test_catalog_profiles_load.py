"""#1973 dev-time smoke test: the prompt-size check's profile loader keeps the `@` envelope keys agents read.

Generation profiles carry the v1.0 envelope keys (`@accessibility`, ...) as component properties, which
a2ui-agent-sdk rejects for a 1.0 document; ``generate.load_profile`` masks them for the load and
``generate.restore_envelope_keys`` puts them back in the rendered prompt.

Run with ``make catalog-smoke``. Not part of the PR test path (RD-24).
"""

import json
import pathlib
import tempfile
import unittest

from a2ui.core.exceptions import A2uiCatalogError
from a2ui.inference_formats.direct_json import DirectJsonFormat
from generate import ENVELOPE_KEY_PLACEHOLDER, inline_extension_defs, load_catalog, load_profile, restore_envelope_keys

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
CATALOG_DIR = REPO_ROOT / "contract" / "catalogs"
BASIC_PROFILE = CATALOG_DIR / "compose-foundation.generation-profile.json"


def _one_component_document(property_name: str) -> dict:
    return {
        "catalogId": "urn:test:profile:1",
        "protocolVersion": "1.0",
        "components": {"Box": {"type": "object", "properties": {"component": {"const": "Box"}, property_name: {"type": "string"}}}},
    }


class ProfilesLoadTest(unittest.TestCase):
    def test_every_profile_loads(self) -> None:
        paths = sorted(CATALOG_DIR.glob("*.generation-profile.json"))
        self.assertEqual(len(paths), 8, f"expected eight generation profiles, found {paths}")
        for path in paths:
            with self.subTest(profile=path.name):
                load_profile(path, CATALOG_DIR)

    def test_rendered_prompt_is_the_profile_as_written(self) -> None:
        prompt = restore_envelope_keys(DirectJsonFormat([load_profile(BASIC_PROFILE, CATALOG_DIR)]).prompt_generator.generate())
        self.assertIn('"@accessibility"', prompt)
        self.assertNotIn(ENVELOPE_KEY_PLACEHOLDER, prompt)
        document = inline_extension_defs(CATALOG_DIR)(json.loads(BASIC_PROFILE.read_text(encoding="utf-8")))
        for name, component in document["components"].items():
            with self.subTest(component=name):
                self.assertIn(json.dumps(component, separators=(",", ":")), prompt)

    def test_profile_holding_the_placeholder_is_refused(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = pathlib.Path(tmp) / "x.generation-profile.json"
            path.write_text(json.dumps(_one_component_document(ENVELOPE_KEY_PLACEHOLDER + "label")), encoding="utf-8")
            with self.assertRaises(ValueError):
                load_profile(path, CATALOG_DIR)

    def test_load_catalog_still_rejects_an_envelope_key(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = pathlib.Path(tmp) / "x-catalog.json"
            path.write_text(json.dumps(_one_component_document("@x")), encoding="utf-8")
            with self.assertRaises(A2uiCatalogError):
                load_catalog(path, CATALOG_DIR)


if __name__ == "__main__":
    unittest.main()
