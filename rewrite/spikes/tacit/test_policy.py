import copy
import itertools
import json
import unittest
from pathlib import Path

from policy import READS, generate


class PolicyTest(unittest.TestCase):
    def setUp(self):
        self.role = json.loads(Path("roles.json").read_text())

    def test_exact_intersection_for_every_subset(self):
        names = sorted(READS)
        permissions = sorted(set().union(*READS.values()))
        for selected in itertools.product([False, True], repeat=len(names)):
            for granted in itertools.product([False, True], repeat=len(permissions)):
                role = copy.deepcopy(self.role)
                role["tools"] = {n: sorted(READS[n]) for n, keep in zip(names, selected) if keep}
                role["starterPermissions"] = [p for p, keep in zip(permissions, granted) if keep]
                result = generate(role)
                self.assertEqual(result["reads"], sorted(
                    n for n in role["tools"] if READS[n] <= set(role["starterPermissions"])
                ))
                for key in ["allowedRoots", "commandPermissions", "networkPermissions"]:
                    self.assertEqual(result["libraryConfig"][key], [])
                self.assertFalse(result["libraryConfig"]["classifiedWrite"])

    def test_refuse_unknown_or_changed_declarations(self):
        for tools in [{"write_source": []}, {"get_source": []}, {"passages": ["article-read"]}]:
            self.role["tools"] = tools
            with self.assertRaises(ValueError):
                generate(self.role)

    def test_refuse_unknown_permissions_and_fields(self):
        self.role["starterPermissions"].append("administrator")
        with self.assertRaises(ValueError):
            generate(self.role)
        self.role["extra"] = True
        with self.assertRaises(ValueError):
            generate(self.role)
