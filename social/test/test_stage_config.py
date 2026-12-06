import unittest
import os
import tempfile
from pathlib import Path

from validate_stage_config import (
    EXPECTED_D1_ID,
    EXPECTED_D1_NAME,
    EXPECTED_RATE_LIMIT_NAMESPACE,
    MIGRATIONS,
    STAGE_WRAPPER,
    TEST_PROJECT,
    validate,
)


class StageConfigValidationTest(unittest.TestCase):
    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.config_path = Path(self.temp_dir.name) / "wrangler.toml"
        self.config = {
            "main": os.path.relpath(STAGE_WRAPPER, self.config_path.parent),
            "vars": {"FIREBASE_PROJECT_ID": TEST_PROJECT},
            "d1_databases": [{
                "binding": "DB",
                "database_name": EXPECTED_D1_NAME,
                "database_id": EXPECTED_D1_ID,
                "migrations_dir": os.path.relpath(MIGRATIONS, self.config_path.parent),
            }],
            "ratelimits": [{"name": "IP_RATE_LIMITER", "namespace_id": EXPECTED_RATE_LIMIT_NAMESPACE}],
        }

    def tearDown(self):
        self.temp_dir.cleanup()

    def test_accepts_stage_wrapper_project_and_bindings(self):
        validate(self.config, self.config_path)

    def test_rejects_worker_entrypoint(self):
        self.config["main"] = "../Echo-social-integration/social/src/worker.js"
        with self.assertRaises(ValueError):
            validate(self.config, self.config_path)

    def test_rejects_non_stage_project(self):
        self.config["vars"]["FIREBASE_PROJECT_ID"] = "echo-85da4"
        with self.assertRaises(ValueError):
            validate(self.config, self.config_path)

    def test_rejects_duplicate_d1_resource(self):
        self.config["d1_databases"].append(self.config["d1_databases"][0].copy())
        with self.assertRaises(ValueError):
            validate(self.config, self.config_path)

    def test_rejects_mismatched_d1_resource(self):
        self.config["d1_databases"][0]["database_id"] = "wrong-test-resource"
        with self.assertRaises(ValueError):
            validate(self.config, self.config_path)

    def test_rejects_mismatched_rate_limit_resource(self):
        self.config["ratelimits"][0]["namespace_id"] = "wrong-test-resource"
        with self.assertRaises(ValueError):
            validate(self.config, self.config_path)

    def test_rejects_environment_overrides(self):
        self.config["env"] = {"stage": {"vars": {"FIREBASE_PROJECT_ID": "other-project"}}}
        with self.assertRaises(ValueError):
            validate(self.config, self.config_path)


if __name__ == "__main__":
    unittest.main()
