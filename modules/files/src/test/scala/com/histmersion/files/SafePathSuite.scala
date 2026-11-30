package com.histmersion
package files

import com.histmersion.util.problem.Text.sentence
import com.histmersion.api.given

import java.nio.file.Paths
import com.histmersion.util.storage.SafePath
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class SafePathSuite extends munit.FunSuite:

  private val base = SafePath.Base("/srv/corpus")

  test("a path inside the corpus resolves"):
    assertEquals(
      SafePath.confine(base, SafePath.Candidate("/srv/corpus/sources")).map(_.toString),
      Right("/srv/corpus/sources")
    )

  test("a RELATIVE path is resolved against the corpus, not the process's cwd"):
    assertEquals(SafePath.confine(base, SafePath.Candidate("sources")).map(_.toString), Right("/srv/corpus/sources"))

  test("escaping is refused, however it is spelled"):
    List("/etc/passwd", "../../etc/passwd", "/srv/corpus/../etc", "/srv/corpus/a/../../etc", "/srv/corpusevil")
      .foreach(p => assert(SafePath.confine(base, SafePath.Candidate(p)).isLeft, s"'$p' MUST be refused"))

  test("the refusal names the configured directory, so it is actionable"):
    val e = SafePath.confine(base, SafePath.Candidate("/etc/passwd")).swap.toOption.get
    assert(e.sentence.contains("/srv/corpus"), e)

  test("a blank base confines to nothing: every path is refused, a relative one is not read from the cwd"):
    List("/etc/passwd", "sources", ".").foreach(p =>
      assert(SafePath.confine(SafePath.Base("  "), SafePath.Candidate(p)).isLeft, s"'$p' MUST be refused")
    )

  test("an empty path is refused whatever the base"):
    assert(SafePath.confine(base, SafePath.Candidate("")).isLeft)
    assert(SafePath.confine(SafePath.Base(""), SafePath.Candidate("   ")).isLeft)

  test("`within` is the same test for an already-built path"):
    assert(SafePath.within(Some(base), Paths.get("/srv/corpus/md/x/paper.md")))
    assert(!SafePath.within(Some(base), Paths.get("/srv/corpus/../etc/shadow")))
    assert(SafePath.within(None, Paths.get("/etc/shadow")), "unconfigured = unconfined")
