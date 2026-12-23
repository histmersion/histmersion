package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.registry.Contribution
import util.database.Schema
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.util.UUID

final class MergePlannerSuite extends FunSuite:
  import MergePlannerSuite.*

  private def accepted(result: Either[Problems, MergePlanner.Result]): MergePlanner.Result =
    result.fold(problems => fail(problems.toString), identity)

  test("live rows retain the master's kind and UID order before ordered tombstones"):
    val source = line(uid(9), PlanRelabels.Label("live"), BundlePlan.Rev("live"))
    val article =
      line(uid(2), PlanRelabels.Label("article"), BundlePlan.Rev("article")).modify(_.kind).setTo(Kind.Article)
    val first = line(uid(8), PlanRelabels.Label("first deleted"), BundlePlan.Rev.deleted)
      .modify(_.presence)
      .setTo(BundlePlan.Presence.Deleted)
    val second = line(uid(3), PlanRelabels.Label("second deleted"), BundlePlan.Rev.deleted)
      .modify(_.presence)
      .setTo(BundlePlan.Presence.Deleted)
    val input = in(Vector(new Run(foreign = Vector(first, article, second, source))))
    val result = accepted(MergePlanner.decide(input, Vector.empty, None))
    assertEquals(
      result.rows.map(_.line.foreign),
      Vector(source.foreign, article.foreign, first.foreign, second.foreign)
    )
    assertEquals(result.lines.map(_.foreign), Vector(article.foreign, source.foreign))

  test("owner pair rankings survive generic orchestration"):
    val first = line(uid(1), PlanRelabels.Label("first"), BundlePlan.Rev("first"))
    val second = line(uid(2), PlanRelabels.Label("second"), BundlePlan.Rev("second"))
    val local = line(uid(8), PlanRelabels.Label("local"), BundlePlan.Rev("local"))
    val matched = Vector(second, first).map(row =>
      SourcePair(
        right = row.uid,
        left = local.uid,
        None,
        PlanQuestions.Text("ranked evidence"),
        SourcePair.Method.Score
      )
    )
    val result = accepted(
      MergePlanner.decide(
        in(
          Vector(
            new Run(
              foreign = Vector(first, second),
              local = Vector(local),
              matched = matched,
              sourceInfo = Run.Info.PairUids
            )
          )
        ),
        Vector.empty,
        None
      )
    )
    assertEquals(result.merge.information, Vector(second, first).map(row => PlanQuestions.Text.read(row.uid.toString)))
    assertEquals(result.matches.sources.map(_.right.label), Vector(first.label, second.label))
    assertEquals(result.matches.sources.flatMap(_.left.map(_.label)), Vector(local.label, local.label))
    assertEquals(result.matches.counts.byScore, PlanMatches.Count(2))
    assertEquals(result.manifest, manifest)
    assertEquals(result.here, in(Vector.empty).here)

  test("a bundle from this instance itself is noted as its own, a bundle from another is not"):
    val row = line(uid(1), PlanRelabels.Label("source"), BundlePlan.Rev("source"))
    val shared = in(Vector(new Run(foreign = Vector(row))))
    val own = shared.modify(_.here).setTo(manifest.instance)
    val note = PlanQuestions.Text.read("this instance's own bundle: rows changed here since are kept")
    assertEquals(accepted(MergePlanner.decide(own, Vector.empty, None)).merge.notes, Vector(note))
    assertEquals(accepted(MergePlanner.decide(shared, Vector.empty, None)).merge.notes, Vector.empty)

  test("a written row's optional link to a record neither here nor in the bundle is left out and noted"):
    val target = uid(9)
    val row = line(uid(1), PlanRelabels.Label("zqowner"), BundlePlan.Rev("owner"))
      .modify(_.dependencies)
      .setTo(Vector(BundlePlan.Dependency(owner = uid(1), target = target, BundlePlan.Requirement.Optional)))
    val result = accepted(MergePlanner.decide(in(Vector(new Run(foreign = Vector(row)))), Vector.empty, None))
    assertEquals(result.omitted.map(_.target), Vector(target))
    assertEquals(result.merge.notes, Vector(PlanQuestions.Text.leftOut(row, target)))
    assert(PlanQuestions.Text.leftOut(row, target).toString.startsWith("entities/sources.ndjson zqowner: its link"))
    val present = in(Vector(new Run(foreign = Vector(row)))).modify(_.live).using(_ + target)
    assertEquals(accepted(MergePlanner.decide(present, Vector.empty, None)).merge.notes, Vector.empty)

  test("what reading the bundle changed is noted in the plan, as information that leaves its hash"):
    val row = line(uid(1), PlanRelabels.Label("source"), BundlePlan.Rev("source"))
    val plain = in(Vector(new Run(foreign = Vector(row))))
    val read = PlanQuestions.Text.read("entities/sources.ndjson line 1: period 0..5 read as 1..5")
    val corrected = plain.modify(_.notes).setTo(Vector(read))
    val noted = accepted(MergePlanner.decide(corrected, Vector.empty, None))
    assertEquals(noted.merge.notes, Vector(read))
    assertEquals(noted.hash, accepted(MergePlanner.decide(plain, Vector.empty, None)).hash)

  test("new owned findings become inserts after their source identity folds") {
    val source = line(uid(1), PlanRelabels.Label("incoming"), BundlePlan.Rev("incoming"))
    val local = line(uid(2), PlanRelabels.Label("local"), BundlePlan.Rev("local"))
    val finding = line(uid(3), PlanRelabels.Label("incoming#1"), BundlePlan.Rev("finding"))
      .modify(_.kind)
      .setTo(Kind.Finding)
      .modify(_.source)
      .setTo(Some(source.uid))
      .modify(_.dependencies)
      .setTo(Vector(BundlePlan.Dependency(owner = uid(3), target = source.uid, BundlePlan.Requirement.Required)))
    val pair =
      SourcePair(right = source.uid, left = local.uid, None, PlanQuestions.Text("score"), SourcePair.Method.Score)
    val fold = PlanMerge.empty.modify(_.folds).setTo(Vector(PlanFolds.Fold(from = source.uid, to = local.uid)))
    val result = accepted(
      MergePlanner.decide(
        in(
          Vector(
            new Run(foreign = Vector(source, finding), local = Vector(local), matched = Vector(pair), early = fold)
          )
        ),
        Vector.empty,
        None
      )
    )
    val child = result.rows.find(_.line.kind == Kind.Finding).get
    assertEquals(child.decision, BundlePlan.Decision.Insert)
    assertEquals(child.line.source, Some(local.uid))
    assertEquals(result.problems, Vector.empty)
  }

  test("owner effects survive both phases and informational projections do not change the plan hash"):
    val row = line(uid(1), PlanRelabels.Label("source"), BundlePlan.Rev("source"))
    val snapshots = PlanMerge.empty
      .modify(_.effects.snapshots)
      .setTo(Set(uid(2)))
      .modify(_.effects.touch)
      .setTo(Set(uid(2)))
    val review = PlanMerge.empty
      .modify(_.effects.reviews)
      .setTo(Vector(PlanRelabels.Label("review")))
      .modify(_.effects.tally)
      .setTo(Vector(PlanMerge.Count.ArticlesBoth))
    val input = in(Vector(new Run(foreign = Vector(row), early = snapshots, merge = review)))
    val result = accepted(MergePlanner.decide(input, Vector.empty, None))
    assertEquals(result.merge.effects.snapshots, Set(uid(2)))
    assertEquals(result.merge.effects.touch, Set(uid(2)))
    assertEquals(result.merge.effects.reviews, Vector(PlanRelabels.Label("review")))
    assertEquals(result.merge.effects.tally, Vector(PlanMerge.Count.ArticlesBoth))
    val described = review
      .modify(_.information)
      .setTo(Vector(PlanQuestions.Text("informational")))
      .modify(_.entries)
      .setTo(Vector(PlanMerge.Entry(Entry.Name("entities/aliases.ndjson"), Bundle.Payload("{}"))))
    val again = accepted(
      MergePlanner.decide(
        in(Vector(new Run(foreign = Vector(row), early = snapshots, merge = described))),
        Vector.empty,
        None
      )
    )
    assertEquals(again.hash, result.hash)
    assertEquals(result.changes, MergePlanner.Changes(1))

  test("identity follows redirects before ledger ancestry and stops at redirect cycles"):
    val a = uid(1)
    val b = uid(2)
    val c = uid(3)
    val input = in(Vector.empty)
      .modify(_.aliases)
      .setTo(Map(a -> b, b -> c))
      .modify(_.ledger)
      .setTo(Map(a -> MergePlanner.LedgerEntry(uid(9), BundlePlan.Ledger(BundlePlan.Rev("r"), None))))
    assertEquals(input.localUid(a), c)
    assertEquals(input.localUid(uid(7)), uid(7))
    val cycle = input.modify(_.aliases).setTo(Map(a -> b, b -> a))
    assertEquals(cycle.localUid(a), b)
    val ledger = input
      .modify(_.aliases)
      .setTo(Map(b -> c))
      .modify(_.ledger)
      .setTo(Map(a -> MergePlanner.LedgerEntry(b, BundlePlan.Ledger(BundlePlan.Rev("r"), None))))
    assertEquals(ledger.localUid(a), c)

  test("localized revisions determine unchanged rows after identity mapping"):
    val foreign = line(uid(1), PlanRelabels.Label("foreign"), BundlePlan.Rev("same"))
    val local = line(uid(2), PlanRelabels.Label("local"), BundlePlan.Rev("same"))
    val input = in(Vector(new Run(foreign = Vector(foreign), local = Vector(local))))
      .modify(_.aliases)
      .setTo(Map(foreign.uid -> local.uid))
    val result = accepted(MergePlanner.decide(input, Vector.empty, None))
    assertEquals(result.rows.map(_.line.uid), Vector(local.uid))
    assertEquals(result.rows.map(_.line.label), Vector(local.label))
    assertEquals(result.rows.map(_.decision), Vector(BundlePlan.Decision.Unchanged))

  test("duplicate detached identities are refused before an input order can choose a row"):
    val first = line(uid(2), PlanRelabels.Label("first"), BundlePlan.Rev("first"))
    val second = first.modify(_.label).setTo(PlanRelabels.Label("second"))
    Vector(Vector(first, second), Vector(second, first)).foreach { rows =>
      val result = MergePlanner.decide(in(Vector(new Run(foreign = rows))), Vector.empty, None)
      assertEquals(result.left.toOption.map(_.toVector), Some(Vector(MergePlanner.Refused.DuplicateForeign(uid(2)))))
    }

  test("a source gate holds its owned rows until an active alternative is selected"):
    val source = line(uid(1), PlanRelabels.Label("source"), BundlePlan.Rev("source"))
    val child = line(uid(3), PlanRelabels.Label("finding"), BundlePlan.Rev("finding"))
      .modify(_.kind)
      .setTo(Kind.Finding)
      .modify(_.source)
      .setTo(Some(source.uid))
    val here = line(uid(2), PlanRelabels.Label("here"), BundlePlan.Rev("here"))
    val gate = question(PlanQuestions.Id("S-gate"))
    val pair = SourcePair(
      right = source.uid,
      left = here.uid,
      Some(gate.id),
      PlanQuestions.Text("score"),
      SourcePair.Method.Score
    )
    val run =
      new Run(foreign = Vector(child, source), local = Vector(here), matched = Vector(pair), sources = Vector(gate))
    val input = in(Vector(run))
    val held = accepted(MergePlanner.decide(input, Vector.empty, None))
    assert(held.rows.forall(_.decision == BundlePlan.Decision.Held))
    val answered = accepted(
      MergePlanner.decide(
        input,
        Vector(PlanQuestions.Answer(gate.id, PlanQuestions.Choice(PlanQuestions.Alternative.Both, None), None)),
        None
      )
    )
    assert(answered.rows.forall(_.decision == BundlePlan.Decision.Insert))

  test("the production fold adapter rejects a chain and accepts a terminal fold"):
    val source = line(uid(1), PlanRelabels.Label("source"), BundlePlan.Rev("source"))
    val here = line(uid(2), PlanRelabels.Label("here"), BundlePlan.Rev("here"))
    val folded = source.modify(_.uid).setTo(here.uid).modify(_.rev).setTo(BundlePlan.Rev("merged"))
    val merge = PlanMerge.empty
      .modify(_.folds)
      .setTo(Vector(PlanFolds.Fold(from = source.uid, to = here.uid)))
      .modify(_.replacements)
      .setTo(Vector(folded))
    val input = in(Vector(new Run(foreign = Vector(source), local = Vector(here), merge = merge)))
    val result = accepted(MergePlanner.decide(input, Vector.empty, None))
    assertEquals(result.rows.map(_.decision), Vector(BundlePlan.Decision.FastForward))
    assertEquals(result.rows.map(_.line.uid), Vector(here.uid))
    val invalid = merge.modify(_.folds).using(_ :+ PlanFolds.Fold(from = here.uid, to = uid(4)))
    val bad = in(Vector(new Run(foreign = Vector(source), local = Vector(here), merge = invalid)))
    assertEquals(
      MergePlanner.decide(bad, Vector.empty, None).left.toOption.map(_.toVector),
      Some(Vector(PlanFolds.Refused.Invalid))
    )

  test("source-dependent owners merge after the verified parent folds are localized"):
    val source = line(uid(1), PlanRelabels.Label("offered"), BundlePlan.Rev("offered"))
    val here = line(uid(2), PlanRelabels.Label("here"), BundlePlan.Rev("here"))
    val child = line(uid(3), PlanRelabels.Label("child"), BundlePlan.Rev("child"))
      .modify(_.kind)
      .setTo(Kind.Goal)
      .modify(_.source)
      .setTo(Some(source.uid))
    val early = PlanMerge.empty
      .modify(_.folds)
      .setTo(Vector(PlanFolds.Fold(from = source.uid, to = here.uid)))
      .modify(_.replacements)
      .setTo(Vector(source.modify(_.uid).setTo(here.uid).modify(_.label).setTo(here.label)))
    val parents = new Run(foreign = Vector(source), local = Vector(here), early = early)
    val children = new Run(
      foreign = Vector(child),
      sourceInfo = Run.Info.SourceUids
    )
    val first = accepted(MergePlanner.decide(in(Vector(children, parents)), Vector.empty, None))
    assertEquals(first.merge.information, Vector(PlanQuestions.Text.read(here.uid.toString)))
    assertEquals(first.rows.find(_.line.foreign == child.foreign).flatMap(_.line.source), Some(here.uid))
    assertEquals(first.merge.folds, early.folds)

  test("merged native replacements pass through final fold and label localization"):
    val source = line(uid(1), PlanRelabels.Label("offered"), BundlePlan.Rev("offered"))
    val here = line(uid(2), PlanRelabels.Label("here"), BundlePlan.Rev("here"))
    val child = line(uid(3), PlanRelabels.Label("child"), BundlePlan.Rev("child"))
      .modify(_.kind)
      .setTo(Kind.Finding)
      .modify(_.source)
      .setTo(Some(source.uid))
      .modify(_.dependencies)
      .setTo(Vector(BundlePlan.Dependency(owner = uid(3), target = source.uid, BundlePlan.Requirement.Required)))
    val combined = source
      .modify(_.uid)
      .setTo(here.uid)
      .modify(_.label)
      .setTo(PlanRelabels.Label("chosen"))
      .modify(_.rev)
      .setTo(BundlePlan.Rev("combined"))
    val rewritten = child.modify(_.rev).setTo(BundlePlan.Rev("combined-child"))
    val merge = PlanMerge.empty
      .modify(_.folds)
      .setTo(Vector(PlanFolds.Fold(from = source.uid, to = here.uid)))
      .modify(_.replacements)
      .setTo(Vector(combined, rewritten))
    val result = accepted(
      MergePlanner.decide(
        in(Vector(new Run(foreign = Vector(source, child), local = Vector(here), merge = merge))),
        Vector.empty,
        None
      )
    )
    assertEquals(result.rows.find(_.line.foreign == source.uid).map(_.line.label), Some(PlanRelabels.Label("chosen")))
    val found = result.rows.find(_.line.foreign == child.uid).map(_.line).getOrElse(fail("finding omitted"))
    assertEquals(found.source, Some(here.uid))
    assertEquals(found.dependencies.map(_.target), Vector(here.uid))
    assertEquals(found.rev, BundlePlan.Rev("combined-child"))
    assertEquals(result.problems, Vector.empty)

  test("rename validation includes both bundle labels and local aliases"):
    val source = line(uid(1), PlanRelabels.Label("source"), BundlePlan.Rev("source"))
    val other = line(uid(2), PlanRelabels.Label("other"), BundlePlan.Rev("other"))
    def renamed(target: PlanRelabels.Label): MergePlanner.Input =
      val merge = PlanMerge.empty
        .modify(_.renames)
        .setTo(Vector(PlanMerge.Rename(source.uid, Kind.Source, from = source.label, to = target)))
      in(Vector(new Run(foreign = Vector(source, other), merge = merge)))
        .modify(_.labels)
        .setTo(Map(Kind.Source -> Set(PlanRelabels.Label("old-alias"))))
    assert(MergePlanner.decide(renamed(other.label), Vector.empty, None).isLeft)
    assert(MergePlanner.decide(renamed(PlanRelabels.Label("old-alias")), Vector.empty, None).isLeft)
    assert(MergePlanner.decide(renamed(PlanRelabels.Label("free")), Vector.empty, None).isRight)

  test("optional references to missing targets are reported without dropping the row"):
    val source = line(uid(1), PlanRelabels.Label("source"), BundlePlan.Rev("source"))
      .modify(_.dependencies)
      .setTo(Vector(BundlePlan.Dependency(owner = uid(1), target = uid(9), BundlePlan.Requirement.Optional)))
    val result = accepted(MergePlanner.decide(in(Vector(new Run(foreign = Vector(source)))), Vector.empty, None))
    assertEquals(result.rows.map(_.decision), Vector(BundlePlan.Decision.Insert))
    assertEquals(result.omitted, source.dependencies)
    assertEquals(result.problems, Vector.empty)

  test("generated input permutations keep total row ordering, decisions and hashes"):
    val lines = Vector(
      line(uid(3), PlanRelabels.Label("é"), BundlePlan.Rev("c")),
      line(uid(1), PlanRelabels.Label("A"), BundlePlan.Rev("a")),
      line(uid(2), PlanRelabels.Label("𐎀"), BundlePlan.Rev("b"))
    )
    val first = accepted(MergePlanner.decide(in(Vector(new Run(foreign = lines))), Vector.empty, None))
    val law = Prop.forAll(Gen.pick(lines.size, lines).map(_.toVector)) { permutation =>
      val repeated = accepted(MergePlanner.decide(in(Vector(new Run(foreign = permutation))), Vector.empty, None))
      repeated.rows == first.rows && repeated.hash == first.hash && repeated.issues.issues == first.issues.issues
    }
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(100), law)
    assert(result.passed, result.toString)

object MergePlannerSuite:
  def uid(index: Int): Id[Record] = Id.of[Record](new UUID(0L, index.toLong))

  def settings: MergeSettings =
    val weight = MatchWeights.Weight(0d)
    val similarity = Fingerprint.Similarity(0d)
    MergeSettings(
      autoMerge = weight,
      newAtMost = weight,
      MinHash.Size(0),
      findingNearAtLeast = similarity,
      findingWithinKm = MergeSettings.Km(0d),
      MatchWeights(
        titleFingerprint = weight,
        titleMain = weight,
        titleSimilar = weight,
        titleSimilarAtLeast = similarity,
        titleTokens = weight,
        titleTokensAtLeast = similarity,
        titleDiffers = weight,
        authorsSame = weight,
        authorsFirst = weight,
        authorsOverlap = weight,
        authorsDisjoint = weight,
        yearEqual = weight,
        yearNear = weight,
        yearReprint = weight,
        yearFar = weight,
        venueEqual = weight,
        venueDiffers = weight,
        bodySame = weight,
        bodySameAtLeast = similarity,
        bodyEdition = weight,
        bodyEditionAtLeast = similarity,
        bodyDiffers = weight,
        bodyDiffersBelow = similarity,
        alias = weight
      ),
      placeWithinKm = MergeSettings.Km(0d),
      placeOverlapAtLeast = similarity,
      minhashSeed = MinHash.Seed(0x9e3779b9)
    )

  def manifest: Bundle.Manifest = Bundle.Manifest(
    Bundle.Format.current,
    Bundle.Version.current,
    Schema.Version("116"),
    Id.of[Bundle](new UUID(0L, 77L)),
    Bundle.Instance(Id.of[Origin](new UUID(0L, 88L)), None),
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

  def line(id: Id[Record], label: PlanRelabels.Label, rev: BundlePlan.Rev): BundlePlan.Line =
    BundlePlan.Line(
      Kind.Source,
      foreign = id,
      uid = id,
      label = label,
      foreignRev = rev,
      rev = rev,
      BundlePlan.Presence.Live,
      Some(id),
      Vector.empty,
      Bundle.Payload("{}")
    )

  def question(id: PlanQuestions.Id): PlanQuestions.Issue = PlanQuestions.Issue(
    id,
    PlanQuestions.Kind.SameWork,
    Kind.Source,
    PlanQuestions.Severity.Blocking,
    PlanQuestions.Text("same work?"),
    left = None,
    right = None,
    Vector.empty,
    Vector(PlanQuestions.Alternative.Map, PlanQuestions.Alternative.Both),
    None,
    None,
    None,
    Set.empty
  )

  def in(runs: Vector[PlanRun]): MergePlanner.Input = MergePlanner.Input(
    manifest,
    Bundle.Instance(Id.of[Origin](new UUID(0L, 99L)), None),
    PlanRuns(runs),
    Map.empty,
    Map.empty,
    tombstoned = Set.empty,
    live = runs.flatMap(_.local.map(_.uid)).toSet,
    Map.empty,
    Map.empty,
    Vector.empty
  )

  final class Run(
      val owner: Contribution.Owner = Contribution.Owner("library"),
      val foreign: Vector[BundlePlan.Line] = Vector.empty,
      val local: Vector[BundlePlan.Line] = Vector.empty,
      matched: Vector[SourcePair] = Vector.empty,
      sources: Vector[PlanQuestions.Issue] = Vector.empty,
      owned: Vector[PlanQuestions.Issue] = Vector.empty,
      rows: Vector[PlanQuestions.Issue] = Vector.empty,
      merge: PlanMerge = PlanMerge.empty,
      early: PlanMerge = PlanMerge.empty,
      sourceInfo: Run.Info = Run.Info.Quiet,
      validation: Option[Problems] = None
  ) extends PlanRun:
    def labels: Map[Kind, Set[PlanRelabels.Label]] = local.groupMap(_.kind)(_.label).view.mapValues(_.toSet).toMap
    def bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
    private def replaced(lines: Vector[BundlePlan.Line]): Either[Problems, PlanRun] =
      Right(
        new Run(
          owner = owner,
          foreign = foreign.map(line => lines.find(_.foreign == line.foreign).getOrElse(line)),
          local = local,
          matched = matched,
          sources = sources,
          owned = owned,
          rows = rows,
          merge = merge,
          early = early,
          sourceInfo = sourceInfo,
          validation = validation
        )
      )
    def matches(input: MergePlanner.Input): Vector[SourcePair] = matched
    def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = sources
    def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = owned
    override def rowQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = super.rowQuestions(context) ++ rows
    override def checked(issue: PlanQuestions.Issue, choice: PlanQuestions.Choice): Option[Either[Problems, Unit]] =
      validation.map(Left(_))
    def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
      val info = sourceInfo match
        case Run.Info.Quiet      => Vector.empty
        case Run.Info.SourceUids => foreign.flatMap(_.source).map(uid => PlanQuestions.Text.read(uid.toString))
        case Run.Info.PairUids   => context.pairs.map(pair => PlanQuestions.Text.read(pair.right.toString))
      replaced(merge.replacements).map(next => PlanRun.Changed(next, merge.modify(_.information).using(_ ++ info)))
    def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(this)
    def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
      replaced(early.replacements).map(next => PlanRun.Changed(next, early))
    def localized(
        mapped: Map[Id[Record], Id[Record]],
        labels: Map[Id[Record], PlanRelabels.Label]
    ): Either[Problems, PlanRun] =
      Right(
        new Run(
          owner = owner,
          foreign = foreign.map { line =>
            val next = mapped.getOrElse(line.uid, line.uid)
            line
              .modify(_.uid)
              .setTo(next)
              .modify(_.label)
              .setTo(labels.getOrElse(next, line.label))
              .modify(_.source)
              .using(_.map(id => mapped.getOrElse(id, id)))
              .modify(_.dependencies)
              .using(
                _.map(dependency =>
                  dependency
                    .modify(_.owner)
                    .using(id => mapped.getOrElse(id, id))
                    .modify(_.target)
                    .using(id => mapped.getOrElse(id, id))
                )
              )
          },
          local = local,
          matched = matched,
          sources = sources,
          owned = owned,
          rows = rows,
          merge = merge,
          early = early,
          sourceInfo = sourceInfo,
          validation = validation
        )
      )

  object Run:
    enum Info:
      case Quiet, SourceUids, PairUids
