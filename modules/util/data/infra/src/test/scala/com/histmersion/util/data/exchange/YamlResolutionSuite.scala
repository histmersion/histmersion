package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.database.Schema
import util.identity.Origin

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.UUID

final class YamlResolutionSuite extends FunSuite:
  private def parsed(text: String): Either[Problems, Resolution] =
    YamlResolution().parse(Resolution.Text.lift.carried(PlanQuestions.Text.read(text)))

  private def accepted(text: String): Resolution = parsed(text).fold(problems => fail(problems.toString), identity)

  test("empty YAML and an empty mapping preserve an empty resolution"):
    Vector("", "# nothing chosen\n", "{}", "null", "~").foreach(text =>
      assertEquals(parsed(text), Right(Resolution.empty))
    )

  test("the file retains bundle identity, case-insensitive policy and sorted nonempty decisions"):
    val value = accepted("""bundle: 00000000-0000-0000-0000-000000000007
plan: an-obsolete-hash
policy:
  editions: SePaRaTe
resolve:
  Z-last: keep-left
  S-open:
  A-first: keep-right
  M-blank: '  '
""")
    assertEquals(value.bundle, Some(Id.of[Bundle](UUID(0L, 7L))))
    assertEquals(value.editions, Some(PlanQuestions.Editions.Separate))
    assertEquals(value.resolve.map(_.issue), Vector(PlanQuestions.Id("A-first"), PlanQuestions.Id("Z-last")))
    assertEquals(
      value.resolve.map(_.choice.kind),
      Vector(PlanQuestions.Alternative.KeepRight, PlanQuestions.Alternative.KeepLeft)
    )

  test("replacement texts preserve empty strings, Unicode and literal block chomping"):
    val value = accepted("""resolve:
  O-empty: file:empty.md
  O-none: file:no-newline.md
  O-one: file:one.md
  O-many: file:many.md
texts:
  O-empty: ''
  O-none: |2-
    ę😀
  O-one: |2
    one
  O-many: |2+
    many

""")
    assertEquals(
      value.resolve.map(_.text),
      Vector(Some(Diff3.Text("")), Some(Diff3.Text("many\n\n")), Some(Diff3.Text("ę😀")), Some(Diff3.Text("one\n")))
    )

  test("malformed roots, tags and structures are refused instead of decoded as empty state"):
    Vector(
      "plain text",
      "[]",
      "resolve: [",
      "!!java.io.File ['/']",
      "policy: text",
      "resolve: []",
      "texts: 3",
      "bundle: not-a-uuid",
      "policy: {editions: unknown}",
      "resolve: {S-one: unknown}"
    ).foreach(text => assert(parsed(text).isLeft, text))

  test("unknown fields and text without a decision are all kept in deterministic order"):
    val result = parsed("""z-unknown: null
a-unknown: 1
policy:
  z-policy: null
  a-policy: x
texts:
  O-without-decision: ''
""").swap.toOption.getOrElse(fail("the invalid file passed"))
    assertEquals(
      result.toVector,
      Vector(
        Resolution.Refused.Unknown(PlanQuestions.Text("a-unknown")),
        Resolution.Refused.Unknown(PlanQuestions.Text("z-unknown")),
        Resolution.Refused.Unknown(PlanQuestions.Text("policy.a-policy")),
        Resolution.Refused.Unknown(PlanQuestions.Text("policy.z-policy")),
        Resolution.Refused.MissingDecision(PlanQuestions.Id("O-without-decision"))
      )
    )

  test("file answers are overridden completely by flags"):
    val file = accepted("""policy: {editions: merge}
resolve: {S-chosen: keep-left, S-other: keep-left}
""")
    val flag = Resolution.Flag.parsed(Resolution.Flag("S-chosen=keep-right")).toOption.get
    val result = file.overriddenBy(Resolution(Vector(flag), Some(PlanQuestions.Editions.Separate), None))
    assertEquals(
      result.resolve.map(_.choice.kind),
      Vector(PlanQuestions.Alternative.KeepLeft, PlanQuestions.Alternative.KeepRight)
    )
    assertEquals(result.editions, Some(PlanQuestions.Editions.Separate))

  test("an invalid decision with text is reported once rather than called absent"):
    val result = parsed("resolve: {O-one: unknown}\ntexts: {O-one: replacement}\n").swap.toOption
      .getOrElse(fail("the invalid decision passed"))
    assertEquals(result.length, 1)

  private def plan(answers: Vector[PlanQuestions.Answer]): MergePlanner.Result =
    val instance = Bundle.Instance(Id.of[Origin](UUID(0L, 1L)), None)
    val manifest = Bundle.Manifest(
      Bundle.Format.current,
      Bundle.Version.current,
      Schema.Version("116"),
      Id.of[Bundle](UUID(0L, 7L)),
      instance,
      since = None,
      asOf = None,
      Vector.empty,
      Bundle.Blobs(Bundle.Blobs.Count(0), Bundle.Bytes(0L)),
      Bundle.Reference(
        places = Bundle.Reference.Count(0),
        placesDigest = None,
        periods = Bundle.Reference.Count(0),
        periodsDigest = None
      )
    )
    val empty = MergePlanner
      .decide(
        MergePlanner.Input(
          manifest,
          instance,
          PlanRuns(Vector.empty),
          Map.empty,
          Map.empty,
          Set.empty,
          Set.empty,
          Map.empty,
          Map.empty,
          Vector.empty
        ),
        Vector.empty,
        None
      )
      .fold(problems => fail(problems.toString), identity)
    val issues = answers.map { answer =>
      val issue = PlanQuestions.Issue(
        answer.issue,
        PlanQuestions.Kind.BodyDiffers,
        Kind.Source,
        PlanQuestions.Severity.Blocking,
        PlanQuestions.Text("the body differs"),
        left = None,
        right = None,
        Vector.empty,
        Vector(PlanQuestions.Alternative.File),
        Some(answer.choice),
        None,
        None,
        Set.empty
      )
      PlanQuestions.Resolved(
        issue,
        None,
        Some(PlanQuestions.Decision(answer.choice, PlanQuestions.DecidedBy.Resolution))
      )
    }
    empty
      .modify(_.issues)
      .setTo(
        PlanQuestions.Result(
          issues = issues,
          errors = Vector.empty,
          applied = answers,
          used = answers,
          declaration = issues
        )
      )

  test("the editable template reads back with identical bundle, policy, choices and text bytes"):
    val endings = Vector(
      Diff3.Text(""),
      Diff3.Text("body"),
      Diff3.Text("body\n"),
      Diff3.Text("body\n\n"),
      Diff3.Text("---\n  indented\n# comment\nę😀\n\n")
    )
    val answers = endings.zipWithIndex.map { (text, index) =>
      PlanQuestions.Answer(
        PlanQuestions.Id.lift.carried(PlanQuestions.Text.read(s"O-$index")),
        PlanQuestions.Choice(PlanQuestions.Alternative.File, Some(PlanRelabels.Label("ę/part.md"))),
        Some(text)
      )
    }
    val result = plan(answers)
    val current = Resolution(answers, Some(PlanQuestions.Editions.Separate), Some(result.manifest.bundleId))
    val template = Resolution.Text.template(result, current)
    assertEquals(YamlResolution().parse(template), Right(current))
