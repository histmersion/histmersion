import os
from pathlib import Path
import re
import subprocess
import unittest


class MigrationIndexTests(unittest.TestCase):
    root = Path(__file__).resolve().parents[3]

    def setUp(self):
        self.files = []
        existing = [path.name for path in self.root.glob("modules/**/src/main/resources/db/migration/**/*.sql") if "target" not in path.relative_to(self.root).parts]
        self.baseline = sorted(existing, key=lambda name: int(re.fullmatch(r"V(\d+)__.*\.sql", name).group(1)))
        self.next_version = max(117, int(re.fullmatch(r"V(\d+)__.*\.sql", self.baseline[-1]).group(1)) + 1)

    def tearDown(self):
        for path in reversed(self.files):
            path.unlink()
        self.build("util-database-infra/Compile/managedResources")

    def fixture(self, area, name):
        path = self.root / "modules" / area / "infra/src/main/resources/db/migration" / name
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("x") as output:
            output.write("SELECT 1;\n")
        self.files.append(path)

    def build(self, command, diagnostic=None):
        result = subprocess.run(
            ["sbt", "--server", "-batch", command], cwd=self.root, env=os.environ.copy(),
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, timeout=600,
        )
        if diagnostic is None:
            self.assertEqual(result.returncode, 0, result.stdout)
        else:
            self.assertNotEqual(result.returncode, 0, result.stdout)
            self.assertIn(diagnostic, result.stdout)
        return result.stdout

    def index(self):
        output = self.build("util-database-infra/Compile/managedResources; show util-database-infra/Compile/resourceManaged")
        indexes = [Path(line.removeprefix("[info] ")) / "db/migration/index.txt" for line in output.splitlines() if line.startswith("[info] ")]
        indexes = [path for path in indexes if path.is_file()]
        self.assertEqual(len(indexes), 1)
        return indexes[0]

    def test_area_owned_migrations_are_indexed_in_version_order(self):
        added = [f"V{self.next_version}__library_index_probe.sql", f"V{self.next_version + 1}__catalogue_index_probe.sql"]
        self.fixture("library", added[0])
        self.fixture("catalogue", "nested/" + added[1])
        index = self.index()
        names = index.read_text().splitlines()
        self.assertEqual(names, self.baseline + added)
        for name in names[-2:]:
            self.assertEqual((index.parent / name).read_text(), "SELECT 1;\n")
        self.build("util-database-infra/testOnly *MigratorSuite *DatabaseMaintenanceSuite; server/testOnly *PostgresMediaStoreSuite *WorkerStartupSuite *HttpReadinessSuite")

    def test_duplicate_version_across_areas_fails(self):
        self.fixture("library", f"V{self.next_version}__library_index_probe.sql")
        self.fixture("catalogue", f"V{self.next_version}__catalogue_index_probe.sql")
        self.build("projects", f"[E-MIG] V{self.next_version} exists 2 times across the build")

    def test_version_order_is_numeric(self):
        boundary = 10 ** len(str(self.next_version))
        for version in range(self.next_version, boundary + 1):
            self.fixture("library", f"V{version}__library_index_probe.sql")
        self.assertEqual(self.index().read_text().splitlines()[-2:], [f"V{boundary - 1}__library_index_probe.sql", f"V{boundary}__library_index_probe.sql"])

    def test_new_version_gap_fails(self):
        self.fixture("library", f"V{self.next_version + 1}__library_index_probe.sql")
        self.build("projects", f"[E-MIG] V{self.next_version + 1}: new migrations must be consecutive from V117; expected V{self.next_version}")

    def test_migration_in_model_resources_fails(self):
        path = self.root / f"modules/library/model/src/main/resources/db/migration/V{self.next_version}__library_index_probe.sql"
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("x") as output:
            output.write("SELECT 1;\n")
        self.files.append(path)
        self.build("projects", "a migration belongs to its owning infra part")


if __name__ == "__main__":
    unittest.main()
