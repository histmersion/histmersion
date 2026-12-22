package com.histmersion
package domain.research.stored

import domain.automation.agents.{Checkpoint, RunApprovals, RunSteps}
import domain.automation.subjects.AgentRun
import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.library.sources.Source
import domain.research.articles.Article
import domain.research.workflows.{CompileArticle, CompileDraft, CompileEvidence}
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class CompileCheckpointsSuite extends FunSuite:
  private val unread = new RunSteps.Codec[RunApprovals.Decided]:
    def read(output: Checkpoint.Output): Either[RunSteps.Feedback, RunApprovals.Decided] =
      Left(RunSteps.Feedback("not read here"))
    def write(value: RunApprovals.Decided): Checkpoint.Output = Checkpoint.Output("{}")

  private val codecs = CompileCheckpoints.codecs(unread)

  private object Typed extends Newtype[String, Pure]:
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))

  private def read[A](codec: RunSteps.Codec[A], document: String): A =
    codec.read(Typed.output(document)).fold(feedback => fail(s"master's checkpoint did not read: $feedback"), identity)

  private def again[A](codec: RunSteps.Codec[A], value: A): Unit =
    assertEquals(codec.read(codec.write(value)), Right(value))

  private def snapshotCreate: String =
    """{"slug":"zq-tin","mode":"create","title":"Tin","kind":"concept","body":"","updatedAt":null,"query":"tin",
      |"topics":["bronze"],"tags":[],"filter":{"to":null,"from":null,"tags":[],"query":"tin","places":[],"status":[],
      |"topics":["bronze"],"authors":[],"extraQueries":[]},"reasons":[]}""".stripMargin

  private def snapshotExtend: String =
    """{"slug":"zq-tin","mode":"extend","title":"Tin","kind":"myth","body":"Tin [[zq2019_tin]].",
      |"updatedAt":"2026-11-12T10:43:37.467263Z","query":"tin","topics":[],"tags":["zqtag"],"filter":null,
      |"reasons":[{"citekey":"zq2022_walls","reason":"about walls"}]}""".stripMargin

  private def found: String =
    """{"filter":"search {query: \"tin\"}","total":2,"sources":[{"citekey":"zq2019_tin","title":"A study","year":2019,
      |"status":"current"},{"citekey":"zq2020_wreck","title":"A wreck","year":null,"status":"contested"}],
      |"toExtract":["zq2020_wreck"]}""".stripMargin

  private def extracted: String =
    """{"citekey":"zq2020_wreck","claims":[{"citekey":"zq2020_wreck","claim":"the wreck is late","quote":"It is late.",
      |"date":"c. 1300 BCE","place":null,"confidence":"contested","ratio":0.94}],"notUsed":null}""".stripMargin

  private def unused: String = """{"citekey":"zq2022_walls","claims":[],"notUsed":"about walls"}"""

  private def evidence: String =
    """{"filter":"search {query: \"tin\"}","total":2,"sources":[{"citekey":"zq2019_tin","title":"A study","year":2019,
      |"status":"current"},{"citekey":"zq2020_wreck","title":"A wreck","year":null,"status":"contested"}],
      |"claims":{"zq2020_wreck":1,"zq2019_tin":3},"edges":[{"from":"zq2020_wreck","kind":"superseded_by","to":"zq2019_tin"}],
      |"disputed":["zq2020_wreck"],"notUsed":[{"citekey":"zq2022_walls","reason":"about walls"}]}""".stripMargin

  private def draft: String =
    """{"slug":"zq-tin","mode":"extend","title":"Tin","kind":"concept","text":"More [[zq2020_wreck]].",
      |"summary":"Where tin came from.","section":"## Disagreements","cited":["zq2020_wreck"],
      |"notUsed":["zq2022_walls: about walls"],"problems":[],"filter":"search {query: \"tin\"}",
      |"reasons":[{"citekey":"zq2022_walls","reason":"about walls"}]}""".stripMargin

  test("master's snapshots read: a new article's filter, an extension's stored reasons and its update token"):
    val created = read(codecs.snapshot, snapshotCreate)
    assertEquals(created.mode, CompileDraft.Mode.Create)
    assertEquals(created.filter.flatMap(_.query), Some(Article.Filter.Query("tin")))
    assertEquals(created.filter.map(_.topics), Some(Vector(Article.Filter.Topic("bronze"))))
    again(codecs.snapshot, created)
    val extended = read(codecs.snapshot, snapshotExtend)
    assertEquals(extended.mode, CompileDraft.Mode.Extend)
    assertEquals(extended.kind, Article.Kind.Word("myth"))
    assert(extended.updatedAt.nonEmpty)
    assertEquals(extended.filter.flatMap(_.query), Some(Article.Filter.Query("tin")))
    assertEquals(extended.tags, Vector(Article.Tag("zqtag")))
    assertEquals(
      extended.reasons,
      Vector(CompileDraft.Reason(Citekey("zq2022_walls"), Article.Rationale("about walls")))
    )
    again(codecs.snapshot, extended)

  test("master's filter, extraction and evidence checkpoints read and write back equal"):
    val sources = read(codecs.found, found)
    assertEquals(sources.toExtract, Vector(Citekey("zq2020_wreck")))
    assertEquals(sources.sources.map(_.status), Vector(Source.Status.Current, Source.Status.Contested))
    assertEquals(sources.sources.map(_.year.isDefined), Vector(true, false))
    again(codecs.found, sources)
    val claims = read(codecs.extracted, extracted)
    assertEquals(claims.claims.map(_.confidence), Vector(Finding.Confidence.Contested))
    assertEquals(claims.dropped, Vector.empty)
    again(codecs.extracted, claims)
    assertEquals(read(codecs.extracted, unused).notUsed, Some(Article.Rationale("about walls")))
    val model = read(codecs.evidence, evidence)
    assertEquals(
      model.weights,
      Vector(
        CompileEvidence.Weight(Citekey("zq2019_tin"), CompileEvidence.Count(3)),
        CompileEvidence.Weight(Citekey("zq2020_wreck"), CompileEvidence.Count(1))
      )
    )
    assertEquals(model.edges.map(_.kind), Vector(Edge.Kind.SupersededBy))
    assertEquals(model.used, Vector(Citekey("zq2019_tin"), Citekey("zq2020_wreck")))
    again(codecs.evidence, model)

  test("master's draft, write, review and close checkpoints read and write back equal"):
    val drafted = read(codecs.drafted, draft)
    assertEquals(drafted.mode, CompileDraft.Mode.Extend)
    assertEquals(drafted.section, Some(Article.Patch.Section("## Disagreements")))
    assertEquals(drafted.reasons.map(_.citekey), Vector(Citekey("zq2022_walls")))
    again(codecs.drafted, drafted)
    val appended = read(codecs.written, """{"written":true,"why":"appended","previousVersion":2901}""")
    assertEquals(appended.written, CompileArticle.Wrote.Written)
    assertEquals(appended.previousVersion, Some(Article.Version.Id(2901L)))
    again(codecs.written, appended)
    assertEquals(
      read(codecs.written, """{"written":false,"why":"the draft was rejected","previousVersion":null}""").written,
      CompileArticle.Wrote.Unwritten
    )
    assertEquals(read(codecs.review, "null"), None)
    assertEquals(
      read(codecs.review, "\"6a1f0c2e-0000-4000-8000-0000000000aa\""),
      Some(AgentRun.Id("6a1f0c2e-0000-4000-8000-0000000000aa"))
    )
    assertEquals(
      read(codecs.closed, "\"compile-article [[zq-tin]]: done\""),
      RunJobs.Progress("compile-article [[zq-tin]]: done")
    )

  test("a document of another shape is refused, not read as an empty step"):
    assert(codecs.snapshot.read(Typed.output("null")).isLeft)
    assert(codecs.found.read(Typed.output("""{"filter":1}""")).isLeft)
    assert(codecs.extracted.read(Typed.output("""{"citekey":"zq2019_tin","claims":[{"confidence":"sure"}]}""")).isLeft)
    assert(codecs.drafted.read(Typed.output("""{"slug":"zq-tin","mode":"rewrite"}""")).isLeft)
