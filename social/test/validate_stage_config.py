"""Validate the separately selected Stage Wrangler config without printing IDs."""

import argparse
import tomllib
from pathlib import Path


TEST_PROJECT = "echo-social-test-261113"
EXPECTED_BINDINGS = {"DB", "IP_RATE_LIMITER"}
EXPECTED_D1_NAME = "echo-social-stage-bbb14eddeb44"
EXPECTED_D1_ID = "f88735a9-cc58-44a0-8fd1-c446868bdc69"
EXPECTED_RATE_LIMIT_NAMESPACE = "26111431"
REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_CONFIG = REPO_ROOT.parent / "echo-social-stage-api-plan" / "wrangler.toml"
STAGE_WRAPPER = REPO_ROOT / "social" / "test" / "stage-api-worker.mjs"
MIGRATIONS = REPO_ROOT / "social" / "migrations"


def validate(config: dict, config_path: Path) -> None:
    if "env" in config:
        raise ValueError("Stage environment overrides are not allowed")

    main = config.get("main")
    if not isinstance(main, str) or (config_path.parent / main).resolve() != STAGE_WRAPPER.resolve():
        raise ValueError("Stage main must resolve to the Stage API wrapper")

    variables = config.get("vars", {})
    if not isinstance(variables, dict) or variables.get("FIREBASE_PROJECT_ID") != TEST_PROJECT:
        raise ValueError("Stage Firebase project must be the isolated test project")

    d1 = config.get("d1_databases", [])
    rate_limiters = config.get("ratelimits", [])
    if not isinstance(d1, list) or len(d1) != 1 or not isinstance(d1[0], dict):
        raise ValueError("Stage must define its pinned D1 resource")
    database = d1[0]
    migrations_dir = database.get("migrations_dir")
    if (database.get("binding") != "DB" or database.get("database_name") != EXPECTED_D1_NAME
            or database.get("database_id") != EXPECTED_D1_ID
            or not isinstance(migrations_dir, str)
            or (config_path.parent / migrations_dir).resolve() != MIGRATIONS.resolve()):
        raise ValueError("Stage D1 resource does not match the pinned test resource")

    if not isinstance(rate_limiters, list) or len(rate_limiters) != 1 or not isinstance(rate_limiters[0], dict):
        raise ValueError("Stage must define its pinned rate-limit resource")
    limiter = rate_limiters[0]
    if (limiter.get("name") != "IP_RATE_LIMITER"
            or limiter.get("namespace_id") != EXPECTED_RATE_LIMIT_NAMESPACE):
        raise ValueError("Stage rate-limit resource does not match the pinned test resource")


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        epilog="Static local-file check only; deployed Worker state, Cloudflare account state, and external overrides are not checked.",
    )
    parser.add_argument("config", nargs="?", type=Path, default=DEFAULT_CONFIG)
    config_path = parser.parse_args().config
    try:
        if not STAGE_WRAPPER.is_file():
            raise ValueError("Stage API wrapper is missing")
        with config_path.open("rb") as config_file:
            validate(tomllib.load(config_file), config_path)
    except (OSError, tomllib.TOMLDecodeError, ValueError):
        print("Stage config validation failed (details omitted to protect account-scoped IDs).")
        return 1
    print("Static Stage config pins match: wrapper, isolated project, DB, and IP rate limiter. Live deployment/account state and external overrides are not checked.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
