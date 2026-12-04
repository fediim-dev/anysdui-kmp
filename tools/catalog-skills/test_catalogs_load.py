"""MIG-05 (#333) dev-time smoke test: upstream's agent SDK loads every vendored catalog once inlined.

Loads each ``contract/catalogs/*-catalog.json`` the way the skill generator does
(``generate.load_catalog``: extension definitions inlined, then the SDK's provider), and re-parses its schema with ``Catalog.from_json``
without passing a protocol version, so the file's own ``protocolVersion`` and UAX #31 identifier checks
are exercised. Upstream's pinned basic catalog is the positive control.

Run with ``make catalog-smoke``. Not part of the PR test path (RD-24).
"""

import json
import pathlib
import unittest

from a2ui.core.catalog import Catalog, CatalogApi
from a2ui.utils import load_examples
from generate import load_catalog

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
CATALOG_DIR = REPO_ROOT / "contract" / "catalogs"
UPSTREAM_BASIC = REPO_ROOT / "contract" / "a2ui" / "basic_catalog.json"
MODEL3D_FUNCTIONS = {"model3d_resetCamera", "model3d_frameContent", "model3d_setCamera"}


def _load(path: pathlib.Path) -> tuple[dict, CatalogApi]:
    schema = json.loads(path.read_text(encoding="utf-8"))
    # a2ui-agent-sdk 0.10.0 refuses a v1.0 catalog that names an external file, so the
    # anysdui_types.<slug>.json refs are inlined first, as the skill generator does (#1584).
    return schema, load_catalog(path, CATALOG_DIR)


class CatalogsLoadTest(unittest.TestCase):
    def test_every_vendored_catalog_loads(self) -> None:
        paths = sorted(CATALOG_DIR.glob("*-catalog.json"))
        self.assertEqual(len(paths), 11, f"expected eleven vendored catalogs, found {paths}")
        for path in paths:
            with self.subTest(catalog=path.name):
                schema, catalog = _load(path)
                self.assertEqual(catalog.catalog_id, schema["catalogId"])
                self.assertEqual(set(catalog.functions), set(schema["functions"]))
                self.assertEqual(set(catalog.components), set(schema["components"]))
                reparsed = Catalog.from_json(catalog.catalog_schema)
                self.assertEqual(reparsed.protocol_version, "1.0")

    def test_generated_examples_load(self) -> None:
        """LLM-01 (#344): ``a2ui.utils.load_examples`` loads every ``contract/catalogs/<slug>/examples`` list."""
        directories = sorted(path for path in CATALOG_DIR.glob("*/examples") if path.is_dir())
        self.assertGreaterEqual(len(directories), 2, f"expected examples for two catalogs, found {directories}")
        for directory in directories:
            slug = directory.parent.name
            with self.subTest(catalog=slug):
                _, catalog = _load(CATALOG_DIR / f"{slug}-catalog.json")
                names = sorted(path.stem for path in directory.glob("*.json"))
                self.assertTrue(names, f"no example in {directory}")
                # Not validated: the raw catalog still holds the anysdui_types.<slug>.json extension
                # refs, which generate.load_catalog inlines. STRICT validation of these lists is ShippedPayloadValidationTest's.
                loaded = load_examples([catalog], str(directory), validate=False)
                for name in names:
                    self.assertIn(f"---BEGIN {name}---", loaded)

    def test_upstream_basic_catalog_loads(self) -> None:
        schema, catalog = _load(UPSTREAM_BASIC)
        self.assertEqual(set(catalog.functions), set(schema["functions"]))

    def test_compose3d_declares_model3d_functions(self) -> None:
        _, catalog = _load(CATALOG_DIR / "compose-3d-catalog.json")
        self.assertTrue(MODEL3D_FUNCTIONS <= set(catalog.functions))


if __name__ == "__main__":
    unittest.main()
