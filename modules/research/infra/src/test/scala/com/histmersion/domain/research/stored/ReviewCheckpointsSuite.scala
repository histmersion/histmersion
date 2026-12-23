package com.histmersion
package domain.research.stored

import domain.automation.agents.{Checkpoint, RunSteps}
import domain.automation.subjects.{Approval, Subject}
import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.sources.Source
import domain.research.articles.{Article, Coverage, Critique, Draft, Slug}
import domain.research.articles.review.Ledger
import domain.research.workflows.{ReviewArticle, ReviewPanel}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class ReviewCheckpointsSuite extends FunSuite:
  private val codecs = ReviewCheckpoints.codecs

  private object Typed extends Newtype[String, Pure]:
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))

  private def read[A](codec: RunSteps.Codec[A], document: String): A =
    codec.read(Typed.output(document)).fold(feedback => fail(s"master's checkpoint did not read: $feedback"), identity)

  private def again[A](codec: RunSteps.Codec[A], value: A): Unit =
    assertEquals(codec.read(codec.write(value)), Right(value))

  private def ledger: String = """{"entries":[],"lessons":[],"slug":"zq-tin","task":null}"""

  private def snapshotPlain: String =
    """{"body":"Tin reached the Aegean by sea [[zqtin2019]].","cited":[{"authors":["Ann Tinley"],
      |"citekey":"zqtin2019","doi":null,"status":"unassessed","title":"Bronze Age tin","year":2019}],"coverage":null,
      |"critiques":[],"kind":"concept","slug":"zq-tin","title":"Tin in the Bronze Age","truncated":false,
      |"updatedAt":"2026-10-24T22:23:06.829499Z"}""".stripMargin

  private def snapshotEarlier: String =
    """{"body":"An older body.","kind":"concept","slug":"zq-old","title":"Old","coverage":null,"truncated":true,
      |"updatedAt":"2026-08-01T10:00:00Z"}""".stripMargin

  private def side(citekey: String, cited: Boolean, mentions: Int): String =
    s"""{"cited":$cited,"citekey":"$citekey","mentions":$mentions,"title":"About $citekey","year":2001}"""

  private def snapshotCovered: String =
    s"""{"body":"Vishaps stand on the slopes [[zqa2001]] [[zqb2001]].","kind":"concept","slug":"zq-vishap",
       |"title":"Vishaps","truncated":false,"updatedAt":"2026-10-24T22:23:01.011374Z",
       |"cited":[{"authors":["A. One"],"citekey":"zqa2001","doi":"10.1/zqa","status":"current","title":"About zqa2001",
       |"year":2001},{"authors":[],"citekey":"zqb2001","doi":null,"status":"contested","title":"About zqb2001",
       |"year":2001}],
       |"critiques":[{"src":${side("zqc2001", cited = false, 0)},"kinds":["challenges","updates"],
       |"dst":${side("zqa2001", cited = true, 2)},"state":"open","reason":null,"reasonBy":null},
       |{"src":${side("zqd2001", cited = false, 0)},"kinds":["superseded_by"],"dst":${side("zqb2001", cited = true, 1)},
       |"state":"reasoned","reason":"the critique is about another site","reasonBy":"skeptic (agent run 6a1f0c2e)"}],
       |"coverage":{"slug":"zq-vishap","filterLine":"search {query: \\"vishap -vitreous\\"}","total":9,"checked":9,
       |"filter":{"to":null,"from":null,"tags":[],"query":"vishap -vitreous","places":[],"status":[],"topics":[],
       |"authors":[],"extraQueries":[]},
       |"cited":[{"authors":["A. One"],"citekey":"zqa2001","status":"current","title":"About zqa2001","year":2001}],
       |"notUsed":[{"reason":"another valley","source":{"authors":[],"citekey":"zqe2001","status":"unassessed",
       |"title":"About zqe2001","year":null}}],"citedOutside":["zqb2001"],
       |"statuses":[{"count":1,"status":"current"},{"count":1,"status":"unassessed"}],
       |"edges":[{"from":"zqd2001","kind":"superseded_by","to":"zqb2001"}],
       |"searches":[{"query":"vishap","total":4,"cited":["zqa2001"]}],
       |"reasons":[{"citekey":"zqe2001","reason":"another valley"}],
       |"drift":[{"kind":"reason-outside-filter","citekeys":["zqf2001"]}],
       |"eventLeads":[{"eventId":"ev-1","findingsNear":3,"kind":"eruption","label":"An eruption","provider":"gvp",
       |"size":null,"years":"−2400"}],
       |"critiques":[{"src":${side("zqc2001", cited = false, 0)},"kinds":["refutes"],
       |"dst":${side("zqa2001", cited = true, 2)},"state":"addressed","reason":null,"reasonBy":null}]}}""".stripMargin

  private def rulesMajor: String =
    """{"escalated":false,"evidence":[{"citekey":"zqtin2019","offset":120,"quote":"one ton of tin","ratio":0.97}],
      |"fix":"fix it","id":"R1","kind":"date","pair":null,"problem":"the date has no support in the record",
      |"quote":"The date of the wreck is argued","reviewer":"rules","severity":"major",
      |"where":"Disagreements"}""".stripMargin

  private def skepticMajor: String =
    """{"escalated":true,"evidence":[],"fix":"cite the critique","id":"S2","kind":"missing-critique",
      |"pair":{"src":"zqc2001","dst":"zqa2001"},"problem":"the critique is missing","quote":"Vishaps stand",
      |"reviewer":"skeptic","severity":"major","where":"Background"}""".stripMargin

  private def coldMinor: String =
    """{"escalated":false,"evidence":[],"fix":"define it","id":"C1","kind":"term","problem":"vishap is not defined",
      |"quote":"","reviewer":"cold-reader","severity":"minor","where":"Intro"}""".stripMargin

  private def mechanical: String =
    """[{"escalated":false,"evidence":[],"fix":"cite it","id":"M1","kind":"uncited","problem":"a paragraph with no [[citekey]]",
      |"quote":"","reviewer":"mechanical","severity":"minor","where":"¶3"}]""".stripMargin

  private def rules: String =
    s"""{"checks":[],"emptySlots":[],"explainBack":null,"findings":[$rulesMajor],
       |"notMaterial":[],"proposals":[],"reviewer":"rules","spotChecks":[{"citekey":"zqtin2019",
       |"claim":"reached the Aegean by sea","ratio":1.0,"recordQuote":"The ship carried one ton of tin.",
       |"tool":"get_source","verdict":"attributable"}],"verdict":"MAJOR"}""".stripMargin

  private def skeptic: String =
    s"""{"checks":[{"fixed":false,"id":"S1","note":"still argued","quote":"The date of the wreck is argued"}],
       |"emptySlots":[],"explainBack":null,
       |"findings":[$skepticMajor],
       |"notMaterial":[{"by":null,"dst":"zqb2001","reason":"another site","src":"zqd2001"}],
       |"proposals":[{"citekey":"zqtin2019","edgeKind":"refutes","evidence":"the newer study reassigns the tin",
       |"kind":"edge","quote":"the tin came from Central Asia","status":null,"target":"zqtin2024"}],
       |"reviewer":"skeptic","spotChecks":[],"verdict":"MAJOR"}""".stripMargin

  private def coldEarlier: String =
    """{"checks":[],"verdict":"PASS","findings":[],"reviewer":"cold-reader","proposals":[],"emptySlots":["open"],
      |"explainBack":"It asks how tin reached the Aegean."}""".stripMargin

  private def merged: String =
    s"""{"deferred":["S2"],"emptySlots":[],"explainBack":"It asks how tin reached the Aegean.",
       |"findings":[$rulesMajor,$skepticMajor],
       |"proposals":[],"round":3,"verdict":"MAJOR"}""".stripMargin

  private def mergedEarlier: String =
    s"""{"round":1,"verdict":"MINOR","findings":[$coldMinor],"proposals":[],
       |"emptySlots":[],"explainBack":null}""".stripMargin

  private def proposals: String =
    """["approval 12 waits for a person: edge [[zqtin2019]] refutes [[zqtin2024]]"]"""

  private def fixer: String =
    """{"applied":["R1"],"body":"Tin, the scarce half of bronze, reached the Aegean by sea [[zqtin2019]].",
      |"edits":[{"anchor":"Tin reached the Aegean by sea","index":1,"op":"replace","problem":null,
      |"text":"Tin, the scarce half of bronze, reached the Aegean by sea"},{"anchor":"Gone","index":2,"op":"delete",
      |"problem":{"kind":"anchor","detail":"not found"},"text":""}],
      |"notFixed":[{"id":"C2","reason":"left unanswered"}],"notes":"","pairsAside":[{"by":null,"dst":"zqb2001",
      |"reason":"not material","src":"zqd2001"}],"reasons":[{"citekey":"zqe2001","reason":"another valley"}],
      |"rejected":[{"citekey":"zqtin2019","id":"S1","quote":"Its cargo dates to about 1320 BCE.","ratio":1.0,
      |"reason":"the record dates it"}],"repaired":["S3"],"repairs":["¶2: cited [[zqc2001]]"],
      |"setAside":[{"id":"S4","pair":{"src":"zqc2001","dst":"zqa2001"},"reason":"about another claim"}],
      |"unresolvedMoved":["the mines"],"unverified":["S5"],"wontFix":[{"id":"R3","reason":"style"}],
      |"wordsAfter":38,"wordsBefore":33}""".stripMargin

  private def fixerEarlier: String =
    """{"body":"A revised body.","edits":[],"notes":"see R1","applied":["R1"],"reasons":[],"wontFix":[],"rejected":[],
      |"unverified":[],"wordsAfter":3,"wordsBefore":3,"unresolvedMoved":[]}""".stripMargin

  private def patched: String = """{"written":true,"conflict":false,"previousVersion":42}"""

  private def recheck: String =
    """{"checks":[{"fixed":true,"id":"R1","note":"checked","quote":"Tin, the scarce half of bronze"}],"findings":[],
      |"lessons":["quote the record"],"reviewer":"rules"}""".stripMargin

  private def record: String =
    "\"review-article [[zq-tin]]: round 1 → MINOR (R:0 C:0 S:1 M:0) (agent run 6a1f0c2e); ledger 0 fixed, 1 open\""

  test("M2: the first ledger step keeps the loop's shape; master's has none, and the live settings then decide"):
    val master = read(codecs.started, ledger)
    assertEquals(master.loop, None)
    assertEquals(master.ledger.entries, Vector.empty)
    val shaped = ReviewArticle.Started(
      master.ledger,
      Some(ReviewArticle.Loop(Ledger.Round(3), ReviewArticle.FinalPanel.Clear, ReviewPanel.MinRatio(0.6)))
    )
    again(codecs.started, shaped)
    again(codecs.started, master)
    assertEquals(codecs.ledger.read(codecs.started.write(shaped)), Right(master.ledger))
    assert(codecs.started.read(Typed.output("[]")).isLeft)

  test("master's ledger and snapshot checkpoints read, with and without coverage, in every recorded version"):
    assertEquals(read(codecs.ledger, ledger).entries, Vector.empty)
    val plain = read(codecs.snapshot, snapshotPlain)
    assertEquals(plain.slug, Slug("zq-tin"))
    assertEquals(plain.coverage, None)
    assertEquals(plain.truncated, ReviewArticle.Snapshot.Truncated.Whole)
    assertEquals(plain.cited.map(_.status), Vector(Some(Source.Status.Unassessed)))
    assertEquals(plain.cited.map(_.authors), Vector(Vector(Source.Author("Ann Tinley"))))
    val earlier = read(codecs.snapshot, snapshotEarlier)
    assertEquals(earlier.truncated, ReviewArticle.Snapshot.Truncated.Truncated)
    assertEquals((earlier.cited, earlier.critiques), (Vector.empty, Vector.empty))
    val covered = read(codecs.snapshot, snapshotCovered)
    val coverage = covered.coverage.getOrElse(fail("the snapshot's coverage did not read"))
    assertEquals(coverage.filter.query, Some(Article.Filter.Query("vishap -vitreous")))
    assertEquals(coverage.total, Coverage.Count(9))
    assertEquals(coverage.notUsed.map(_.reason), Vector(Some(Article.Rationale("another valley"))))
    assertEquals(coverage.notUsed.map(_.source.year), Vector(None))
    assertEquals(coverage.edges.map(_.kind), Vector(Edge.Kind.SupersededBy))
    assertEquals(coverage.reasons.map(_.target), Vector(Article.Target("zqe2001")))
    assertEquals(coverage.drift.map(_.kind), Vector(Coverage.Drift.Kind.ReasonOutside))
    assertEquals(coverage.leads.map(_.size), Vector(None))
    assertEquals(coverage.statuses.map(_.status), Vector(Source.Status.Current, Source.Status.Unassessed))
    assertEquals(coverage.critiques.map(_.state), Vector(Critique.State.Addressed))
    assertEquals(covered.cited.map(_.doi), Vector(Some(Source.Doi("10.1/zqa")), None))
    assertEquals(
      covered.critiques.map(_.kinds),
      Vector(Vector(Edge.Kind.Challenges, Edge.Kind.Updates), Vector(Edge.Kind.SupersededBy))
    )
    assertEquals(covered.critiques.map(_.dst.citing), Vector(Critique.Citing.Cited, Critique.Citing.Cited))
    assertEquals(covered.critiques.map(_.dst.mentions), Vector(Critique.Mentions(2), Critique.Mentions(1)))
    assertEquals(
      covered.critiques.flatMap(_.reason).map(reason => (reason.slug, reason.src, reason.dst, reason.text, reason.by)),
      Vector(
        (
          Slug("zq-vishap"),
          Citekey("zqd2001"),
          Citekey("zqb2001"),
          Article.Rationale("the critique is about another site"),
          Critique.Setter("skeptic (agent run 6a1f0c2e)")
        )
      )
    )
    Vector(plain, earlier, covered).foreach(again(codecs.snapshot, _))

  test(
    "master's panel reports read: spot-checks, proposals, checks, not-material rulings, an earlier report's absent fields"
  ):
    val found = read(codecs.report, rules)
    assertEquals(found.reviewer, Ledger.Reviewer.Rules)
    assertEquals(found.verdict, ReviewArticle.Verdict.Major)
    assertEquals(found.findings.map(_.id), Vector(Ledger.Finding.Id("R1")))
    assertEquals(found.findings.flatMap(_.evidence).map(_.offset), Vector(Some(Ledger.Evidence.Offset(120))))
    assertEquals(found.spotChecks.map(_.tool), Vector(ReviewArticle.SpotCheck.Tool("get_source")))
    val doubts = read(codecs.report, skeptic)
    assertEquals(doubts.checks.map(_.fixed), Vector(Ledger.Check.Fixed.Unfixed))
    assertEquals(
      doubts.findings.flatMap(_.pair),
      Vector(Ledger.Pair(src = Citekey("zqc2001"), dst = Citekey("zqa2001")))
    )
    assertEquals(doubts.notMaterial.map(_.by), Vector(None))
    assertEquals(doubts.proposals.map(_.kind), Vector(Approval.Kind("edge")))
    assertEquals(doubts.proposals.flatMap(_.target), Vector(Subject("zqtin2024")))
    assertEquals(doubts.proposals.map(_.status), Vector(None))
    val earlier = read(codecs.report, coldEarlier)
    assertEquals(earlier.reviewer, Ledger.Reviewer.ColdReader)
    assertEquals(earlier.emptySlots, Vector(ReviewArticle.Slot("open")))
    assertEquals((earlier.spotChecks, earlier.notMaterial), (Vector.empty, Vector.empty))
    Vector(found, doubts, earlier).foreach(again(codecs.report, _))
    val code = read(codecs.mechanical, mechanical)
    assertEquals(code.map(_.reviewer), Vector(Ledger.Reviewer.Mechanical))
    assertEquals(read(codecs.mechanical, "[]"), Vector.empty)
    again(codecs.mechanical, code)

  test("master's merged results, proposals, re-checks and record line read"):
    val last = read(codecs.merged, merged)
    assertEquals(last.round, Ledger.Round(3))
    assertEquals(last.deferred, Vector(Ledger.Finding.Id("S2")))
    assertEquals(last.majors.map(_.id), Vector(Ledger.Finding.Id("R1")))
    val earlier = read(codecs.merged, mergedEarlier)
    assertEquals((earlier.deferred, earlier.verdict), (Vector.empty, ReviewArticle.Verdict.Minor))
    Vector(last, earlier).foreach(again(codecs.merged, _))
    val lines = read(codecs.proposals, proposals)
    assertEquals(lines.size, 1)
    again(codecs.proposals, lines)
    val checked = read(codecs.recheck, recheck)
    assertEquals(checked.reviewer, Ledger.Reviewer.Rules)
    assertEquals(checked.checks.map(_.fixed), Vector(Ledger.Check.Fixed.Fixed))
    assertEquals(checked.lessons, Vector(Ledger.Lesson.Text("quote the record")))
    again(codecs.recheck, checked)
    val line = read(codecs.record, record)
    again(codecs.record, line)

  test("master's fix and patch read whole, an earlier fix without the convergence fields too"):
    val fix = read(codecs.fix, fixer)
    assertEquals(fix.applied, Vector(Ledger.Finding.Id("R1")))
    assertEquals(fix.edits.map(_.op), Vector(Draft.Op.Replace, Draft.Op.Delete))
    assertEquals(fix.edits.map(_.skipped.isDefined), Vector(false, true))
    assertEquals(fix.rejected.map(_.citekey), Vector(Citekey("zqtin2019")))
    assertEquals(fix.setAside.map(_.pair), Vector(Ledger.Pair(src = Citekey("zqc2001"), dst = Citekey("zqa2001"))))
    assertEquals(fix.notFixed.map(_.id), Vector(Ledger.Finding.Id("C2")))
    assertEquals(fix.wontFix.map(_.reason), Vector(Ledger.Reason("style")))
    assertEquals(fix.pairsAside.map(_.pair.src), Vector(Citekey("zqd2001")))
    assertEquals(fix.reasons.map(_.citekey), Vector(Citekey("zqe2001")))
    assertEquals((fix.wordsBefore, fix.wordsAfter), (Draft.Words(33), Draft.Words(38)))
    assertEquals(fix.answer.repaired, Vector(Ledger.Finding.Id("S3")))
    again(codecs.fix, fix)
    val earlier = read(codecs.fix, fixerEarlier)
    assertEquals((earlier.setAside, earlier.repaired, earlier.notFixed), (Vector.empty, Vector.empty, Vector.empty))
    assertEquals(earlier.notes, ReviewArticle.Fix.Notes("see R1"))
    again(codecs.fix, earlier)
    val patch = read(codecs.patched, patched)
    assertEquals(
      patch,
      ReviewArticle.Patched(
        written = ReviewArticle.Patched.Written.Written,
        previous = Some(Article.Version.Id(42L)),
        conflict = ReviewArticle.Patched.Conflict.Clean
      )
    )
    again(codecs.patched, patch)

  test("a run paused at skeptic-check-2 reads every recorded step through the codec its name names"):
    val one = Ledger.Round(1)
    val two = Ledger.Round(2)
    val recorded = Vector(
      ReviewArticle.Step.ledger -> ledger,
      ReviewArticle.Step.snapshot(one) -> snapshotCovered,
      ReviewArticle.Step.mechanical(one) -> "[]",
      ReviewArticle.Step.panel(Ledger.Reviewer.Rules, one) -> rules,
      ReviewArticle.Step.panel(Ledger.Reviewer.ColdReader, one) -> coldEarlier,
      ReviewArticle.Step.panel(Ledger.Reviewer.Skeptic, one) -> skeptic,
      ReviewArticle.Step.ledger(one) -> ledger,
      ReviewArticle.Step.merge(one) -> merged,
      ReviewArticle.Step.proposals(one) -> "[]",
      ReviewArticle.Step.fixer(one) -> fixer,
      ReviewArticle.Step.patch(one) -> patched,
      ReviewArticle.Step.snapshot(two) -> snapshotCovered,
      ReviewArticle.Step.mechanical(two) -> mechanical,
      ReviewArticle.Step.recheck(Ledger.Reviewer.Rules, two) -> recheck,
      ReviewArticle.Step.recheck(Ledger.Reviewer.Skeptic, two) -> recheck.replace("\"rules\"", "\"skeptic\"")
    )
    def readable(name: Checkpoint.Name, document: String): Boolean =
      val output = Typed.output(document)
      val panels = Ledger.Reviewer.panel
      if name == ReviewArticle.Step.ledger || name == ReviewArticle.Step.ledger(one) then
        codecs.ledger.read(output).isRight
      else if name == ReviewArticle.Step.snapshot(one) || name == ReviewArticle.Step.snapshot(two) then
        codecs.snapshot.read(output).isRight
      else if name == ReviewArticle.Step.mechanical(one) || name == ReviewArticle.Step.mechanical(two) then
        codecs.mechanical.read(output).isRight
      else if panels.exists(reviewer => name == ReviewArticle.Step.panel(reviewer, one)) then
        codecs.report.read(output).isRight
      else if name == ReviewArticle.Step.merge(one) then codecs.merged.read(output).isRight
      else if name == ReviewArticle.Step.proposals(one) then codecs.proposals.read(output).isRight
      else if name == ReviewArticle.Step.fixer(one) then codecs.fix.read(output).isRight
      else if name == ReviewArticle.Step.patch(one) then codecs.patched.read(output).isRight
      else if panels.exists(reviewer => name == ReviewArticle.Step.recheck(reviewer, two)) then
        codecs.recheck.read(output).isRight
      else false
    assertEquals(recorded.filterNot((name, document) => readable(name, document)).map(_._1), Vector.empty)

  test("a null, cut or foreign checkpoint is refused, never read as an empty step"):
    assert(codecs.snapshot.read(Typed.output("null")).isLeft)
    assert(codecs.fix.read(Typed.output("{\"body\":")).isLeft)
    assert(codecs.report.read(Typed.output(rules.replace("\"reviewer\":\"rules\"", "\"reviewer\":\"editor\""))).isLeft)
    assert(codecs.merged.read(Typed.output(merged.replace("\"severity\":\"major\"", "\"severity\":\"grave\""))).isLeft)
    assert(codecs.ledger.read(Typed.output("[]")).isLeft)
    assert(codecs.patched.read(Typed.output("{}")).isLeft)
