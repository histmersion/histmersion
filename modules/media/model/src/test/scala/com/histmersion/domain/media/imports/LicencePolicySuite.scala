package com.histmersion
package domain.media.imports

import domain.kernel.rights.Licence

import munit.FunSuite

final class LicencePolicySuite extends FunSuite:
  test("settings name the policy and unknown or all-rights-reserved never pass"):
    val policy = LicencePolicy.of(Licence.AllowList("cc0, CC-BY ,all-rights-reserved,unknown,bogus"))
    assertEquals(policy.allowed, Set(Licence.Family.Cc0, Licence.Family.CcBy))
    assert(policy.allows(Licence.classify(Licence.Statement("cc-by-4.0"))))
    assert(!policy.allows(Licence.classify(Licence.Statement("cc-by-sa-4.0"))))
    assert(!policy.allows(Licence.classify(Licence.Statement("All rights reserved"))))
    assert(!LicencePolicy(Set(Licence.Family.Unknown)).allows(Licence.unknown(Licence.Statement("x"))))
    assertEquals(LicencePolicy.of(Licence.AllowList.from("")).allowed, Set.empty[Licence.Family])
