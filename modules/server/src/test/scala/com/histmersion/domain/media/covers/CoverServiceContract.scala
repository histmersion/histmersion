package com.histmersion
package domain.media.covers

import com.histmersion.domain.media.{MediaStores, MediaStoreSuite}
import com.histmersion.domain.library.Citekey
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
abstract class CoverServiceContract extends MediaStoreSuite:

  stest("no source: nothing to illustrate, no cover to ask for") { s =>
    assertEquals(
      s.covers
        .illustrationCandidates(
          None,
          refresh = CoverService.CandidatesRefresh.Refresh,
          CoverService.CandidatesLimit(10)
        ),
      Nil
    )
    assertEquals(
      s.covers.coverCandidates(
        Some(Citekey("zq")),
        refresh = CoverService.CandidatesRefresh.Reuse,
        CoverService.CandidatesLimit(10)
      ),
      Nil
    )
  }

class CoverServiceInMemorySuite extends CoverServiceContract with MediaStoreSuite.InMemory
class CoverServiceDbSuite extends CoverServiceContract with MediaStoreSuite.OnDatabase
