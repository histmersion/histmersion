package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.database.{SharedState, SharedTransactor}
import util.identity.{Record, Tombstone}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

import scala.annotation.tailrec
import scala.caps.SharedCapability

trait MergePlanner extends SharedCapability:
  def plan(request: MergePlanner.Request)(using Granted.SettingsRead): Either[Problems, MergePlanner.Result]

object MergePlanner:
  final case class Request(
      manifest: Bundle.Manifest,
      entries: Vector[PlanMerge.Entry],
      answers: Vector[PlanQuestions.Answer],
      editions: Option[PlanQuestions.Editions],
      settings: MergeSettings,
      bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty,
      problems: Vector[Problems] = Vector.empty,
      notes: Vector[PlanQuestions.Text] = Vector.empty
  ) derives CanEqual

  final case class LedgerEntry(local: Id[Record], revision: BundlePlan.Ledger) derives CanEqual

  final case class Input(
      manifest: Bundle.Manifest,
      here: Bundle.Instance,
      runs: PlanRuns,
      aliases: Map[Id[Record], Id[Record]],
      ledger: Map[Id[Record], LedgerEntry],
      tombstoned: Set[Id[Record]],
      live: Set[Id[Record]],
      labels: Map[Kind, Set[PlanRelabels.Label]],
      remembered: Map[PlanQuestions.Id, PlanQuestions.Choice],
      problems: Vector[Problems],
      bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty,
      removedAliases: Map[PlanRelabels.Label, Bundle.Time] = Map.empty,
      fragments: Map[Bundle.Digest, Vector[Diff3.Text]] = Map.empty,
      notes: Vector[PlanQuestions.Text] = Vector.empty
  ):
    def localUid(foreign: Id[Record]): Id[Record] =
      @tailrec def follow(uid: Id[Record], seen: Set[Id[Record]]): Id[Record] = aliases.get(uid) match
        case Some(next) if !seen(next) => follow(next, seen + next)
        case Some(_) | None            => uid
      if aliases.contains(foreign) then follow(foreign, Set(foreign))
      else ledger.get(foreign).map(_.local).filter(_ != foreign).fold(foreign)(uid => follow(uid, Set(uid)))

  final case class Result(
      hash: Hash,
      rows: Vector[BundlePlan.Row],
      issues: PlanQuestions.Result,
      fates: Map[Id[Record], SourceFate],
      merge: PlanMerge,
      problems: Vector[Problems],
      omitted: Vector[BundlePlan.Dependency],
      lines: Vector[BundlePlan.Line],
      manifest: Bundle.Manifest,
      here: Bundle.Instance,
      matches: PlanMatches,
      preview: Vector[PlanMerge.Entry],
      skippedAliases: Set[PlanRelabels.Label],
      needsApply: Vector[PlanQuestions.Text],
      wanted: Wanted,
      tombstones: Vector[Tombstone] = Vector.empty
  ):
    def changes: Changes = Changes.of(
      rows.count(_.decision.effect == BundlePlan.Effect.WriteRow) + merge.folds.size +
        merge.renames.count(_.side == PlanMerge.Side.Local) + merge.effects.anchors.size +
        merge.effects.tombstones.size + merge.effects.copies.size
    )

  type Changes = Changes.T
  final case class Wanted(sketches: Set[Bundle.Digest], bodies: Set[Bundle.Digest]) derives CanEqual
  object Changes extends Newtype[Int, Pure]:
    private[MergePlanner] def of(value: Int): Changes = carry(value)

  trait Snapshots extends SharedCapability:
    def texts(request: Request): Either[Problems, Set[Bundle.Digest]] =
      val _ = request
      Right(Set.empty)
    def detached(request: Request): Either[Problems, Detached]
    def materialized(request: Request, detached: Detached): Either[Problems, Input]

  trait Detached derives CanEqual

  def apply(transactor: SharedTransactor, snapshots: Snapshots): MergePlanner = Implementation(transactor, snapshots)

  final private class Implementation(transactor: SharedTransactor, snapshots: Snapshots) extends MergePlanner:
    def plan(request: Request)(using Granted.SettingsRead): Either[Problems, Result] =
      transactor
        .readOnly(snapshots.detached(request))
        .flatMap(detached => snapshots.materialized(request, detached))
        .flatMap(input => decide(input, request.answers, request.editions))

  final class InMemory(state: SharedState[Unit], snapshots: Snapshots) extends MergePlanner:
    def plan(request: Request)(using Granted.SettingsRead): Either[Problems, Result] =
      state
        .readOnly(snapshots.detached(request))
        .flatMap(detached => snapshots.materialized(request, detached))
        .flatMap(input => decide(input, request.answers, request.editions))

  def decide(
      input: Input,
      answers: Vector[PlanQuestions.Answer],
      editions: Option[PlanQuestions.Editions]
  ): Either[Problems, Result] =
    val raw = input.runs.foreign
    val locals = input.runs.local.map(line => line.uid -> line).toMap
    val asked = raw
      .flatMap(line =>
        Vector(line.uid) ++ line.source ++ line.dependencies
          .flatMap(dependency => Vector(dependency.owner, dependency.target))
      )
      .toSet ++ input.runs.identities
    val mapped = asked.map(uid => uid -> input.localUid(uid)).filter((foreign, local) => foreign != local).toMap
    val labels = locals.view.mapValues(_.label).toMap
    for
      _ <- duplicate(raw.map(_.foreign)).map(uid => NonEmptyVector.one(Refused.DuplicateForeign(uid))).toLeft(())
      _ <- duplicate(input.runs.local.map(_.uid)).map(uid => NonEmptyVector.one(Refused.DuplicateLocal(uid))).toLeft(())
      runs <- input.runs.localized(mapped, labels)
      pairs = runs.matches(input)
      fates = raw
        .filter(line => line.kind == Kind.Source && line.presence == BundlePlan.Presence.Live)
        .map { source =>
          val local = input.localUid(source.foreign)
          val fate =
            if input.tombstoned(local) && !locals.contains(local) then SourceFate.Deleted
            else if locals.contains(local) then
              SourceFate.Same(local, if local == source.foreign then SourceFate.Via.Uid else SourceFate.Via.Ledger)
            else
              pairs
                .find(_.right == source.foreign)
                .fold[SourceFate](SourceFate.New)(pair =>
                  pair.gate.fold[SourceFate](SourceFate.Auto(pair))(issue => SourceFate.Gate(pair, issue))
                )
          source.foreign -> fate
        }
        .toMap
      initial = runs.foreign.zipWithIndex
        .map { (line, rank) =>
          val local = BundlePlan.Local(
            locals.get(line.uid).map(_.rev),
            if input.tombstoned(line.uid) then BundlePlan.Presence.Deleted else BundlePlan.Presence.Live,
            input.ledger.get(line.foreign).map(_.revision)
          )
          val membership = if input.manifest.instance.id == input.here.id then BundlePlan.Membership.Own
          else BundlePlan.Membership.Shared
          val held = line.source.flatMap(fates.get).exists {
            case SourceFate.Auto(_) | SourceFate.Gate(_, _)                  => true
            case SourceFate.Same(_, _) | SourceFate.Deleted | SourceFate.New => false
          }
          val decision =
            if line.presence == BundlePlan.Presence.Deleted then local.tombstone(membership)
            else if held && !locals.contains(line.uid) then BundlePlan.Decision.Held
            else BundlePlan(foreign = line.foreignRev, localized = line.rev, local).entity(membership)
          rank -> BundlePlan.Row(line, local.rev, decision)
        }
        .sortWith((one, other) =>
          if one._2.line.presence == BundlePlan.Presence.Deleted && other._2.line.presence == BundlePlan.Presence.Deleted
          then one._1 < other._1
          else ordered(one = one._2.line, other = other._2.line)
        )
        .map(_._2)
      context = PairQuestions(input, initial, fates, pairs, Vector.empty)
      sources = runs.sourceQuestions(context)
      sourced = PairQuestions(input, initial, fates, pairs, sources)
      owned = runs.ownedQuestions(sourced)
      owning = PairQuestions(input, initial, fates, pairs, sources ++ owned)
      questions = PlanQuestions(sources ++ owned ++ runs.rowQuestions(owning))
      invalid = answers
        .flatMap(answer =>
          questions.drafts
            .find(_.id == answer.issue)
            .flatMap(issue => runs.checked(issue, answer.choice).flatMap(_.left.toOption).map(answer.issue -> _))
        )
        .toMap
      resolved = questions.resolved(answers, input.remembered, editions, invalid)
      first <- runs.first(owning, resolved)
      firstFolds <- PlanFolds.of(first.merge.folds)
      _ <- validRenames(input, raw, first.merge.renames)
      firstLabels = (first.merge.replacements.map(line => line.uid -> line.label) ++ first.merge.renames.map(rename =>
        rename.uid -> rename.to
      )).toMap
      parents <- first.next.localized(firstFolds.folds.map(fold => fold.from -> fold.to).toMap, firstLabels)
      parentLines = parents.foreign.map(line => line.foreign -> line).toMap
      citekeys = raw
        .filter(line => line.kind == Kind.Source && line.presence == BundlePlan.Presence.Live)
        .sortWith((one, other) => one.foreign.precedes(other.foreign))
        .flatMap(line =>
          parentLines.get(line.foreign).filter(_.label != line.label).map(next => line.label -> next.label)
        )
        .toMap ++ parents.relabels
      relinked <- parents.relinked(citekeys)
      remaining = PairQuestions(
        input,
        initial.map(row => row.modify(_.line).setTo(parentLines.getOrElse(row.line.foreign, row.line))),
        fates,
        pairs,
        sources ++ owned
      )
      changed <- relinked.merged(remaining, resolved)
      contributions = first.merge.followedBy(changed.merge)
      folds <- PlanFolds.of(contributions.folds)
      _ <- validRenames(input, raw, contributions.renames)
      renamed = (changed.next.foreign.map(line => line.uid -> line.label) ++ contributions.replacements.map(line =>
        line.uid -> line.label
      ) ++
        contributions.renames.map(rename => rename.uid -> rename.to)).toMap
      folded <- changed.next.localized(folds.folds.map(fold => fold.from -> fold.to).toMap, renamed)
      projected <- folded.projected
      preview <- folded.preview
    yield
      val emitted = contributions
        .modify(_.entries)
        .using(_ ++ projected)
        .modify(_.effects.touch)
        .using(_ ++ contributions.folds.map(_.to))
        .modify(_.effects.tally)
        .using(_ ++ Vector.fill(contributions.folds.size)(PlanMerge.Count.Redirects))
      val finalLines = folded.foreign.map(line => line.foreign -> line).toMap
      val issueOf = resolved.issues.filter(_.condition.isEmpty)
      val resolvedRows = initial.map { row =>
        val line = finalLines.getOrElse(row.line.foreign, row.line)
        val current = locals.get(line.uid).map(_.rev)
        val direct = issueOf
          .filter(issue =>
            issue.issue.right.exists(_.uid == line.foreign) ||
              issue.issue.right.isEmpty && issue.issue.left.exists(_.uid == line.uid)
          )
          .filter(issue =>
            Set(
              PlanQuestions.Kind.ChangedBothSides,
              PlanQuestions.Kind.DeletedThereChangedHere,
              PlanQuestions.Kind.LabelTaken,
              PlanQuestions.Kind.ArticleDiverged
            )(issue.issue.kind)
          )
          .flatMap(_.decision)
          .headOption
          .map(_.choice.kind)
        val decision = contributions.overrides.getOrElse(
          line.foreign,
          if folds.folds.exists(_.from == line.foreign) then
            if current.contains(line.rev) then BundlePlan.Decision.Unchanged else BundlePlan.Decision.FastForward
          else
            direct match
              case Some(PlanQuestions.Alternative.KeepLeft) =>
                if row.decision == BundlePlan.Decision.Conflict then BundlePlan.Decision.Kept
                else BundlePlan.Decision.Skip
              case Some(PlanQuestions.Alternative.KeepRight) =>
                if line.presence == BundlePlan.Presence.Deleted then BundlePlan.Decision.Delete
                else BundlePlan.Decision.FastForward
              case _ if row.decision == BundlePlan.Decision.Held && row.line.source.flatMap(fates.get).exists {
                    case SourceFate.Auto(_)        => true
                    case SourceFate.Gate(_, issue) => resolved.decision(issue).nonEmpty
                    case SourceFate.Same(_, _) | SourceFate.Deleted | SourceFate.New => false
                  } =>
                BundlePlan.Decision.Insert
              case _ => row.decision
        )
        BundlePlan.Row(line, current, decision)
      }
      val dependencies = resolvedRows.flatMap(_.line.dependencies)
      val cascaded = BundlePlan.cascaded(
        resolvedRows.map(row => row.line.uid -> row.decision).toMap,
        dependencies,
        input.tombstoned -- input.live
      )
      val rows =
        resolvedRows.map(row => BundlePlan.Row(row.line, row.localRev, cascaded.getOrElse(row.line.uid, row.decision)))
      val gone = rows
        .filter(row =>
          Set(
            BundlePlan.Decision.Delete,
            BundlePlan.Decision.RecordTombstone,
            BundlePlan.Decision.SkipDeleted,
            BundlePlan.Decision.Skip
          )(row.decision)
        )
        .map(_.line.uid)
        .toSet
      val live = input.live ++ rows
        .filter(row =>
          row.decision match
            case BundlePlan.Decision.Insert | BundlePlan.Decision.FastForward | BundlePlan.Decision.Unchanged |
                BundlePlan.Decision.KeepLocal | BundlePlan.Decision.Kept | BundlePlan.Decision.Conflict =>
              true
            case BundlePlan.Decision.Delete | BundlePlan.Decision.RecordTombstone | BundlePlan.Decision.SkipDeleted |
                BundlePlan.Decision.Skip | BundlePlan.Decision.Held =>
              false
        )
        .map(_.line.uid)
      val written = rows
        .filter(row => row.decision == BundlePlan.Decision.Insert || row.decision == BundlePlan.Decision.FastForward)
        .map(_.line.uid)
        .toSet
      val missing = dependencies
        .filter(dependency => written(dependency.owner) && (!live(dependency.target) || gone(dependency.target)))
        .distinct
        .sortWith((one, other) =>
          if one.owner != other.owner then one.owner.precedes(other.owner)
          else if one.target != other.target then one.target.precedes(other.target)
          else one.requirement.ordinal < other.requirement.ordinal
        )
      val problems = input.problems ++ missing
        .filter(_.requirement == BundlePlan.Requirement.Required)
        .map(dependency =>
          NonEmptyVector.one(Refused.MissingReference(owner = dependency.owner, target = dependency.target))
        )
      val requirements = PlanRequirements(input, rows, emitted, resolved, fates)
      val reference = input.runs.runs.flatMap(_.reference).headOption
      val referenceNotes = Option
        .when(reference.exists(_ != input.manifest.reference))(
          ReferenceCount.notice(input.manifest.reference)
        )
        .toVector
      val ownNotes = Option
        .when(input.manifest.instance.id == input.here.id)(
          PlanQuestions.Text.read("this instance's own bundle: rows changed here since are kept")
        )
        .toVector
      val leftOut = missing
        .filter(_.requirement == BundlePlan.Requirement.Optional)
        .flatMap(dependency =>
          rows.find(_.line.uid == dependency.owner).map(row => PlanQuestions.Text.leftOut(row.line, dependency.target))
        )
      val reported = emitted
        .modify(_.information)
        .using(emitted.notices ++ requirements.information ++ _)
        .modify(_.notes)
        .using(input.notes ++ _ ++ referenceNotes ++ ownNotes ++ leftOut)
      val hash = Hash.of(input.manifest, raw, rows, resolved, reported, problems, fates)
      Result(
        hash,
        rows,
        resolved,
        fates,
        reported,
        problems,
        missing.filter(_.requirement == BundlePlan.Requirement.Optional),
        folded.foreign.filter(_.presence == BundlePlan.Presence.Live),
        input.manifest,
        input.here,
        PlanMatches.of(input, fates),
        folded.foreign
          .filter(_.presence == BundlePlan.Presence.Live)
          .map(line => PlanMerge.Entry(line.kind.entry, line.payload)) ++ preview,
        folded.runs.flatMap(_.skippedAliases).toSet,
        requirements.lines,
        Wanted(runs.runs.flatMap(_.sketchesWanted(input)).toSet, runs.runs.flatMap(_.bodiesWanted(pairs)).toSet),
        folded.runs.flatMap(_.tombstones)
      )

  private def ordered(one: BundlePlan.Line, other: BundlePlan.Line): Boolean =
    if one.presence != other.presence then one.presence.ordinal < other.presence.ordinal
    else if one.kind != other.kind then one.kind.ordinal < other.kind.ordinal
    else if one.foreign != other.foreign then one.foreign.precedes(other.foreign)
    else one.presence.ordinal < other.presence.ordinal

  private def duplicate(ids: Vector[Id[Record]]): Option[Id[Record]] =
    ids
      .groupBy(identity)
      .iterator
      .filter(_._2.size > 1)
      .map(_._1)
      .toVector
      .sortWith((one, other) => one.precedes(other))
      .headOption

  private object ReferenceCount extends Newtype[Int, Pure]:
    def notice(value: Bundle.Reference): PlanQuestions.Text = PlanQuestions.Text.read(
      s"the gazetteer/periods differ from the bundle's (bundle: ${unwrap(lift.carried(value.places))} places, ${unwrap(lift.carried(value.periods))} periods) — events point into them by id"
    )

  private def validRenames(
      input: Input,
      foreign: Vector[BundlePlan.Line],
      renames: Vector[PlanMerge.Rename]
  ): Either[Problems, Unit] =
    @tailrec def loop(rest: List[Kind]): Either[Problems, Unit] = rest match
      case Nil          => Right(())
      case kind :: tail =>
        val taken =
          input.labels.getOrElse(kind, Set.empty) ++ input.runs.local.filter(_.kind == kind).map(_.label) ++ foreign
            .filter(_.kind == kind)
            .map(_.label)
        val proposed =
          renames.filter(_.kind == kind).map(rename => PlanRelabels.Rename(from = rename.from, to = rename.to))
        PlanRelabels.of(taken, proposed) match
          case Left(problems) => Left(problems)
          case Right(_)       => loop(tail)
    loop(renames.map(_.kind).distinct.sortBy(_.ordinal).toList)

  type Hash = Hash.T
  object Hash extends Newtype[String, Pure]:
    private[exchange] def of(
        manifest: Bundle.Manifest,
        raw: Vector[BundlePlan.Line],
        rows: Vector[BundlePlan.Row],
        questions: PlanQuestions.Result,
        merge: PlanMerge,
        problems: Vector[Problems],
        fates: Map[Id[Record], SourceFate]
    ): Hash =
      def text[T, C](value: T)(using source: Newtype.Lift[T, String, C]): String = unwrap(lift.carried(value))
      val rowParts = rows.map { row =>
        val prefix =
          s"${row.line.foreign.toString}>${row.line.uid.toString}:${row.decision.toString}:${text(row.line.rev)}:"
        row.localRev.fold(prefix)(revision => prefix + text(revision))
      }
      val issueParts =
        questions.issues.map(issue =>
          text(issue.issue.id) + "=" + issue.decision.fold("")(decision => text(decision.choice.wire))
        )
      val renames = merge.renames
        .filter(_.side == PlanMerge.Side.Local)
        .map(rename => s"(${rename.uid.toString},${text(rename.from)},${text(rename.to)})")
      val folds = merge.folds.flatMap(fold =>
        raw
          .find(_.foreign == fold.from)
          .map(line => s"Fold(${line.kind.toString},${fold.from.toString},${fold.to.toString})")
      )
      val anchors = merge.effects.anchors.map { fix =>
        val at = fix.anchor.fold("None")(value => s"Some(Anchor(${value.start.toString},${value.end.toString}))")
        s"AttestationFix(${fix.uid.toString},$at,${fix.chunk.toString},${fix.action == PlanMerge.AnchorAction.Drop})"
      }
      val matches = raw
        .filter(_.kind == Kind.Source)
        .sortWith((one, other) =>
          if one.label == other.label then one.foreign.precedes(other.foreign)
          else summon[Ordering[PlanRelabels.Label]].lt(one.label, other.label)
        )
        .flatMap(source =>
          def line(left: Option[Id[Record]], outcome: String): String =
            s"${source.foreign.toString}>${left.fold("")(_.toString)}:$outcome"
          fates.get(source.foreign).toVector.flatMap {
            case SourceFate.Same(_, _)    => Vector.empty
            case SourceFate.New           => Vector(line(None, "new"))
            case SourceFate.Deleted       => Vector(line(None, "deleted-here"))
            case SourceFate.Auto(pair)    => Vector(line(Some(pair.left), "auto-merge"))
            case SourceFate.Gate(pair, _) => Vector(line(Some(pair.left), "needs-decision"))
          }
        )
      val parts = Vector(manifest.bundleId.toString) ++ matches ++ issueParts ++ problems
        .flatMap(_.toVector)
        .map(_.toString) ++ rowParts ++ (renames ++ anchors ++ folds).sorted
      val bytes = MessageDigest.getInstance("SHA-256").digest(parts.mkString("\n").getBytes(UTF_8))
      carry(bytes.map(byte => f"${byte & 0xff}%02x").mkString.take(8))

  enum Refused extends Problem derives CanEqual:
    case MissingReference(owner: Id[Record], target: Id[Record])
    case DuplicateForeign(uid: Id[Record])
    case DuplicateLocal(uid: Id[Record])
    def outcome: Outcome = Outcome.Refused
