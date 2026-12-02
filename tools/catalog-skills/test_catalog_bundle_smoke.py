"""LLM-02 (#345) dev-time smoke test: upstream's capabilities resolver takes the M3 catalog bundle inline.

Pins what ``a2ui-agent-sdk`` 0.10.0 does with ``contract/catalogs/compose-material3-catalog.bundle.json`` as an
``inlineCatalogs`` entry of the ``1.0`` renderer capabilities, with inline catalogs accepted:

- the bundle as vendored is accepted: the SDK validates its ``functions``, and ``openUrl`` names
  ``allowedCallers: rendererOnly`` beside ``requiresUserActivation`` (the SDK reads an absent ``allowedCallers`` as
  not ``rendererOnly`` and refuses the function), so the bundle becomes an active catalog of its own with its
  functions (0.7.0 merged its ``components`` into the agent's base catalog);
- the bundle without ``functions`` is an active catalog too, and the SDK renders the prompt for it.

Run with ``make catalog-smoke``. Not part of the PR test path (RD-24).
"""

import json
import pathlib
import unittest

from a2ui.inference_formats.direct_json import DirectJsonFormat
from a2ui.processor.catalog_config import CatalogConfig
from a2ui.utils import resolve_catalogs

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
M3_BUNDLE = REPO_ROOT / "contract" / "catalogs" / "compose-material3-catalog.bundle.json"
UPSTREAM_BASIC = REPO_ROOT / "contract" / "a2ui" / "basic_catalog.json"


def _resolve(bundle: dict) -> list:
    base = CatalogConfig.from_path(str(UPSTREAM_BASIC))
    capabilities = {"1.0": {"supportedCatalogIds": [], "inlineCatalogs": [bundle]}}
    return resolve_catalogs([base], capabilities, accepts_inline_catalogs=True)


class CatalogBundleSmokeTest(unittest.TestCase):
    def test_full_bundle_is_accepted_with_its_functions(self) -> None:
        bundle = json.loads(M3_BUNDLE.read_text(encoding="utf-8"))
        catalogs = _resolve(bundle)
        self.assertEqual([c.catalog_id for c in catalogs], [bundle["catalogId"]])
        open_url = catalogs[0].functions["openUrl"]
        print(f"\nfull M3 bundle: selected, {len(catalogs[0].functions)} functions")
        self.assertEqual(open_url.allowed_callers, "rendererOnly")
        self.assertTrue(open_url.requires_user_activation)

    def test_bundle_components_become_a_catalog_and_render_a_prompt(self) -> None:
        bundle = json.loads(M3_BUNDLE.read_text(encoding="utf-8"))
        bundle.pop("functions")
        catalogs = _resolve(bundle)
        self.assertEqual([c.catalog_id for c in catalogs], [bundle["catalogId"]])
        prompt = DirectJsonFormat(catalogs).prompt_generator.generate()
        print(f"\nM3 bundle without functions: selected, prompt {len(prompt)} characters")
        for name in bundle["components"]:
            self.assertIn(name, catalogs[0].components)
            self.assertIn(name, prompt)


if __name__ == "__main__":
    unittest.main()
