package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.data.{CataloguePlan, CatalogueProtocol}
import domain.catalogue.evidence.passages.Passage
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Diff3,
  Kind,
  MergePlanner,
  PairQuestions,
  PlanFolds,
  PlanMerge,
  PlanQuestions,
  PlanRelabels,
  PlanRun,
  SourceFate,
  SourcePair
}
import util.data.registry.Contribution
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class AttestationPlan(
    attestations: CataloguePlan.Sides[AttestationPlan.Row],
    raw: Vector[AttestationPlan.Row],
    encoding: AttestationPlan.Encoding
) extends PlanRun:
  import AttestationPlan.*
  import PlanQuestions.Alternative as Alt

  def owner: Contribution.Owner = CatalogueProtocol.contribution.owner
  def foreign: Vector[BundlePlan.Line] = attestations.right.map(_.line)
  def local: Vector[BundlePlan.Line] = attestations.left.map(_.line)
  def labels: Map[Kind, Set[PlanRelabels.Label]] = Map.empty
  def bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
  override def identities: Set[Id[Record]] = attestations.right.flatMap(_.target.uid).toSet
  override def bodiesWanted(pairs: Vector[SourcePair]): Set[Bundle.Digest] =
    val positioned = (raw ++ attestations.left)
      .filter(_.position.presence != Attestation.Anchor.Unpositioned)
      .flatMap(_.line.source)
      .toSet
    pairs
      .filter(pair => pair.rightBody != pair.leftBody && (positioned(pair.right) || positioned(pair.left)))
      .flatMap(pair => pair.rightBody.toVector ++ pair.leftBody)
      .toSet
  def matches(input: MergePlanner.Input): Vector[SourcePair] = Vector.empty
  def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
  def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] = Right(
    PlanRun.Changed(this, PlanMerge.empty)
  )
  def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(this)

  private def incoming(pair: SourcePair, context: PairQuestions): Vector[Row] = raw.filter(row =>
    row.line.source.contains(pair.right) && !context.input.live(context.input.localUid(row.line.foreign)) &&
      !context.input.runs.local.exists(_.uid == context.input.localUid(row.line.foreign))
  )
  private def tried(context: PairQuestions): Vector[Tried] = context.pairs.flatMap { pair =>
    val bodyIssue = context.drafts.find(issue =>
      issue.kind == PlanQuestions.Kind.BodyDiffers && issue.right.exists(_.uid == pair.right)
    )
    val alternatives = bodyIssue match
      case Some(issue) =>
        Vector(
          Alternative(Some(Alt.KeepLeft), pair.leftBody, Some(PlanQuestions.Condition(issue.id, Alt.KeepLeft))),
          Alternative(Some(Alt.KeepRight), pair.rightBody, Some(PlanQuestions.Condition(issue.id, Alt.KeepRight)))
        )
      case None =>
        Vector(
          Alternative(None, pair.leftBody.orElse(pair.rightBody), pair.gate.map(PlanQuestions.Condition(_, Alt.Map)))
        )
    val rows = incoming(pair, context).map(row => row -> Side.Foreign) ++
      attestations.left.filter(_.line.source.contains(pair.left)).map(row => row -> Side.Local)
    alternatives.flatMap { alternative =>
      rows.sortWith((one, other) => one._1.line.uid.precedes(other._1.line.uid)).flatMap { (row, side) =>
        val own = if side == Side.Foreign then pair.rightBody else pair.leftBody
        if alternative.kept.isEmpty || alternative.kept == own || row.position.presence == Attestation.Anchor.Unpositioned
        then None
        else
          val body = alternative.kept.flatMap(context.input.bodies.get)
          val found = for
            body <- body
            quote <- row.position.quote
            position <- Attestation.Quote.located(
              quote,
              row.position.prefix,
              row.position.suffix,
              row.position.start,
              Passage.Text.lift.carried(body)
            )
          yield Position(
            row.position.quote,
            row.position.prefix,
            row.position.suffix,
            Some(Attestation.CharStart.lift.carried(position.start)),
            Some(Attestation.CharEnd.lift.carried(position.end)),
            Text.chunk(body, alternative.kept.flatMap(context.input.fragments.get).getOrElse(Vector.empty), position)
          )
          val issue = Option.when(found.isEmpty)(question(row, side, pair, alternative))
          Some(Tried(row, side, pair, alternative, found, issue))
      }
    }
  }
  private def question(row: Row, side: Side, pair: SourcePair, alternative: Alternative): PlanQuestions.Issue =
    val tag = alternative.choice.fold(PlanQuestions.Text(""))(_.wire)
    val revision = if side == Side.Foreign then row.line.foreignRev else row.line.rev
    val id = PlanQuestions.Id.of(
      PlanQuestions.Kind.AttestationUnanchored,
      Kind.Attestation,
      right = Vector(row.line.foreign),
      left = Vector(pair.left),
      rightRev = revision,
      leftRev = alternative.kept.fold(BundlePlan.Rev(""))(BundlePlan.Rev.lift.carried(_)),
      tag
    )
    val attestation = PlanQuestions.Side(
      if side == Side.Foreign then row.line.foreign else row.line.uid,
      row.line.label,
      row.position.quote.map(Text.preview).toVector
    )
    val sourceLeft = pair.leftSide.getOrElse(PlanQuestions.Side(pair.left, Text.label(pair.left), Vector.empty))
    val sourceRight = pair.rightSide.getOrElse(PlanQuestions.Side(pair.right, Text.label(pair.right), Vector.empty))
    PlanQuestions.Issue(
      id,
      PlanQuestions.Kind.AttestationUnanchored,
      Kind.Attestation,
      PlanQuestions.Severity.Blocking,
      Text.title(side, sourceLeft.label, alternative.choice),
      left = Some(if side == Side.Foreign then sourceLeft else attestation),
      right = Some(if side == Side.Foreign then attestation else sourceRight),
      Vector(if row.position.quote.exists(Text.present) then
        PlanQuestions.Text("the quote (with its prefix and suffix) was looked for, exactly and with spacing ignored")
      else PlanQuestions.Text("it has a position but no quote, so it cannot be found again")),
      Vector(Alt.Drop, Alt.KeepUnanchored),
      None,
      alternative.condition,
      Some(PlanQuestions.Detail(Text.fields(row.position, side), None)),
      Set.empty
    )
  def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = tried(context).flatMap(_.issue)

  def localized(
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, PlanRun] =
    attestations.right
      .foldLeft[Either[Problems, Vector[Row]]](Right(Vector.empty)) { (done, row) =>
        for
          found <- done
          next <- encoding.localized(row, mapped, labels)
        yield found :+ next
      }
      .map(next => this.modify(_.attestations.right).setTo(next))

  def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    val tries = tried(context)
    val accepted = context.pairs.filter(pair =>
      context.fates.get(pair.right).exists {
        case SourceFate.Auto(_)        => true
        case SourceFate.Gate(_, issue) => answers.decision(issue).exists(_.kind == Alt.Map)
        case SourceFate.Same(_, _) | SourceFate.Deleted | SourceFate.New => false
      }
    )
    accepted
      .foldLeft[Either[Problems, State]](Right(State(attestations.right, PlanMerge.empty))) { (done, pair) =>
        val bodyIssue = context.drafts
          .find(issue => issue.kind == PlanQuestions.Kind.BodyDiffers && issue.right.exists(_.uid == pair.right))
        val alternative = bodyIssue.map(issue => answers.decision(issue.id).fold(Alt.KeepLeft)(_.kind))
        val relevant = tries.filter(value => value.pair.right == pair.right && value.alternative.choice == alternative)
        val locals = attestations.left.filter(_.line.source.contains(pair.left))
        val foreign = incoming(pair, context)
        for
          previous <- done
          merged <- foreign.foldLeft[Either[Problems, State]](Right(previous)) { (done, original) =>
            for
              state <- done
              next <- state.rows.find(_.line.foreign == original.line.foreign) match
                case None      => Right(state)
                case Some(row) =>
                  val held =
                    locals.find(left =>
                      same(left = left.target, right = row.target) && left.position.quote == row.position.quote
                    )
                  held match
                    case Some(left) =>
                      encoding
                        .folded(left, row.line)
                        .map(next =>
                          State(
                            state.rows.map(value => if value.line.foreign == row.line.foreign then next else value),
                            state.merge.followedBy(
                              PlanMerge.empty
                                .modify(_.folds)
                                .setTo(Vector(PlanFolds.Fold(from = row.line.foreign, to = left.line.uid)))
                                .modify(_.replacements)
                                .setTo(Vector(next.line))
                            )
                          )
                        )
                    case None =>
                      relevant
                        .find(value => value.side == Side.Foreign && value.row.line.foreign == row.line.foreign) match
                        case None          => Right(state)
                        case Some(attempt) =>
                          attempt.found match
                            case Some(position) =>
                              encoding
                                .positioned(row, position)
                                .map(next =>
                                  State(
                                    state.rows
                                      .map(value => if value.line.foreign == row.line.foreign then next else value),
                                    state.merge.followedBy(
                                      PlanMerge.empty
                                        .modify(_.replacements)
                                        .setTo(Vector(next.line))
                                        .modify(_.effects.tally)
                                        .setTo(Vector(PlanMerge.Count.AttestationsReanchored))
                                    )
                                  )
                                )
                            case None
                                if attempt.issue
                                  .flatMap(issue => answers.decision(issue.id))
                                  .exists(_.kind == Alt.KeepUnanchored) =>
                              encoding
                                .positioned(row, row.position.unpositioned)
                                .map(next =>
                                  State(
                                    state.rows
                                      .map(value => if value.line.foreign == row.line.foreign then next else value),
                                    state.merge
                                      .followedBy(PlanMerge.empty.modify(_.replacements).setTo(Vector(next.line)))
                                  )
                                )
                            case None =>
                              Right(
                                State(
                                  state.rows.filterNot(_.line.foreign == row.line.foreign),
                                  state.merge.followedBy(
                                    PlanMerge.empty
                                      .modify(_.overrides)
                                      .setTo(Map(row.line.foreign -> BundlePlan.Decision.Skip))
                                      .modify(_.effects.tombstones)
                                      .setTo(Vector(PlanMerge.Tombstone(row.line.uid, Kind.Attestation, row.origin)))
                                      .modify(_.effects.tally)
                                      .setTo(Vector(PlanMerge.Count.AttestationsDropped))
                                  )
                                )
                              )
            yield next
          }
        yield
          @tailrec def local(rest: List[Tried], merge: PlanMerge): PlanMerge = rest match
            case Nil             => merge
            case attempt :: tail =>
              val keep = attempt.issue.flatMap(issue => answers.decision(issue.id)).exists(_.kind == Alt.KeepUnanchored)
              val anchor = attempt.found
                .flatMap(_.start.zip(attempt.found.flatMap(_.end)))
                .map((start, end) =>
                  PlanMerge
                    .Location(start = PlanMerge.Offset.lift.carried(start), end = PlanMerge.Offset.lift.carried(end))
                )
              val chunk = attempt.found.flatMap(_.chunk).map(PlanMerge.Chunk.lift.carried(_))
              val action = if anchor.nonEmpty || keep then PlanMerge.AnchorAction.Keep else PlanMerge.AnchorAction.Drop
              val tally = if anchor.nonEmpty then Vector(PlanMerge.Count.AttestationsReanchored)
              else if action == PlanMerge.AnchorAction.Drop then Vector(PlanMerge.Count.AttestationsDropped)
              else Vector.empty
              local(
                tail,
                merge.followedBy(
                  PlanMerge.empty
                    .modify(_.effects.anchors)
                    .setTo(Vector(PlanMerge.Anchor(attempt.row.line.uid, anchor, chunk, action)))
                    .modify(_.effects.tally)
                    .setTo(tally)
                )
              )
          State(merged.rows, local(relevant.filter(_.side == Side.Local).toList, merged.merge))
      }
      .map(state => PlanRun.Changed(this.modify(_.attestations.right).setTo(state.rows), state.merge))

  private def same(left: Target, right: Target): Boolean = left.kind == right.kind && Text.key(left) == Text.key(right)

object AttestationPlan:
  final case class Target(kind: Attestation.TargetType, id: Attestation.TargetId, uid: Option[Id[Record]])
  final case class Position(
      quote: Option[Attestation.Quote],
      prefix: Option[Attestation.Prefix],
      suffix: Option[Attestation.Suffix],
      start: Option[Attestation.CharStart],
      end: Option[Attestation.CharEnd],
      chunk: Option[Attestation.ChunkOrd]
  ):
    def presence: Attestation.Anchor = if quote.exists(Text.present) || start.nonEmpty then
      Attestation.Anchor.Positional
    else Attestation.Anchor.Unpositioned
    def unpositioned: Position = this.modify(_.start).setTo(None).modify(_.end).setTo(None).modify(_.chunk).setTo(None)
  final case class Row(line: BundlePlan.Line, target: Target, position: Position, origin: Id[Origin])
  private enum Side derives CanEqual:
    case Foreign, Local
  final private case class Alternative(
      choice: Option[PlanQuestions.Alternative],
      kept: Option[Bundle.Digest],
      condition: Option[PlanQuestions.Condition]
  )
  final private case class Tried(
      row: Row,
      side: Side,
      pair: SourcePair,
      alternative: Alternative,
      found: Option[Position],
      issue: Option[PlanQuestions.Issue]
  )
  final private case class State(rows: Vector[Row], merge: PlanMerge)
  trait Encoding:
    def localized(
        value: Row,
        mapped: Map[Id[Record], Id[Record]],
        labels: Map[Id[Record], PlanRelabels.Label]
    ): Either[Problems, Row]
    def folded(value: Row, template: BundlePlan.Line): Either[Problems, Row]
    def positioned(value: Row, position: Position): Either[Problems, Row]
  private object Text extends Newtype[String, Pure]:
    private def raw[T, C](value: T)(using Newtype.Lift[T, String, C]): String = unwrap(lift.carried(value))
    private[AttestationPlan] def present(value: Attestation.Quote): Boolean = raw(value).nonEmpty
    def key(value: Target): Attestation.TargetId =
      value.uid.fold(value.id)(uid => Attestation.TargetId.lift.carried(carry(uid.toString)))
    def label(uid: Id[Record]): PlanRelabels.Label = PlanRelabels.Label.lift.carried(carry(uid.toString))
    def title(
        side: Side,
        source: PlanRelabels.Label,
        alternative: Option[PlanQuestions.Alternative]
    ): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(
        carry(
          s"${if side == Side.Foreign then "the bundle's" else "this collection's"} attestation on ${raw(source)}: its quote is not in the body the merge keeps" +
            alternative.fold("")(value => s" (if the body is ${raw(value.wire)})")
        )
      )
    def preview(value: Attestation.Quote): PlanQuestions.Text =
      val all = raw(value).replaceAll("\\s+", " ").trim
      PlanQuestions.Text.lift.carried(carry(s"«${if all.length <= 80 then all else all.take(79) + "…"}»"))
    def fields(position: Position, side: Side): Vector[PlanQuestions.Field] =
      Vector(
        PlanQuestions.Text("quote") -> position.quote.map(PlanQuestions.Text.lift.carried(_)),
        PlanQuestions.Text("before it") -> position.prefix.map(PlanQuestions.Text.lift.carried(_)),
        PlanQuestions.Text("after it") -> position.suffix.map(PlanQuestions.Text.lift.carried(_))
      ).map((name, value) =>
        PlanQuestions.Field(
          name,
          left = Option.when(side == Side.Local)(value).flatten,
          right = Option.when(side == Side.Foreign)(value).flatten
        )
      )
    def chunk(body: Diff3.Text, fragments: Vector[Diff3.Text], anchor: Passage.Match): Option[Attestation.ChunkOrd] =
      val text = raw(body)
      val start = Passage.Match.Start.rawOf(anchor.start)
      val end = Passage.Match.End.rawOf(anchor.end)
      val quote = text.substring(start, end)
      val before = occurrences(body = text.take(start), needle = quote).size
      fragments.zipWithIndex.iterator
        .flatMap((part, index) =>
          occurrences(body = raw(part), needle = quote).map(_ => Attestation.ChunkOrd.lifted(index))
        )
        .drop(before)
        .nextOption()
    private def occurrences(body: String, needle: String): Vector[Int] =
      if needle.isEmpty then Vector.empty
      else Iterator.iterate(body.indexOf(needle))(start => body.indexOf(needle, start + 1)).takeWhile(_ >= 0).toVector
