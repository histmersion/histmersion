package com.histmersion
package domain.research.data

import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.library.Citekey
import domain.research.articles.{Article, ArticleExchange, ArticlePlan, Slug}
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
  SourcePair
}
import util.data.registry.Contribution
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.nio.charset.StandardCharsets.UTF_8
import java.util.{Locale, UUID}

import scala.annotation.tailrec

final case class ResearchPlan(
    articles: ResearchPlan.Sides[ResearchPlan.Row],
    versions: ResearchPlan.Sides[ResearchPlan.Version],
    aliases: ResearchPlan.Sides[ArticleExchange.Alias],
    history: Map[Id[Record], Vector[ArticlePlan.Version]],
    encoding: ResearchPlan.Encoding,
    raw: Vector[ResearchPlan.Row],
    citekeys: Map[Citekey, Citekey] = Map.empty
) extends PlanRun:
  import ArticlePlan.Outcome as TextOutcome
  import BundlePlan.Decision
  import PlanQuestions.Alternative as Alt
  import ResearchPlan.*

  def owner: Contribution.Owner = ResearchProtocol.contribution.owner
  def foreign: Vector[BundlePlan.Line] = articles.right.map(_.line) ++ versions.right.map(_.line)
  def local: Vector[BundlePlan.Line] = articles.left.map(_.line) ++ versions.left.map(_.line)
  override def identities: Set[Id[Record]] = aliases.right.map(_.articleUid).toSet
  def labels: Map[Kind, Set[PlanRelabels.Label]] = Map(
    Kind.Article ->
      ((articles.left ++ raw).map(_.line.label) ++ aliases.left.map(value =>
        PlanRelabels.Label.lift.carried(value.alias)
      )).toSet
  )
  def bodies: Map[Bundle.Digest, Diff3.Text] = history.values.toVector.flatten
    .map(version => version.text.digest -> Diff3.Text.lift.carried(version.text.body))
    .toMap
  def matches(input: MergePlanner.Input): Vector[SourcePair] = Vector.empty
  def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
  def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] = Right(
    PlanRun.Changed(this, PlanMerge.empty)
  )
  def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(
    this
      .modify(_.citekeys)
      .setTo(
        citekeys.flatMap((from, to) =>
          for
            left <- Citekey.lift.parsed(from).toOption
            right <- Citekey.lift.parsed(to).toOption
          yield left -> right
        )
      )
  )

  private def pairs(context: PairQuestions): Vector[Pair] =
    val conflicts = context.rows
      .filter(row =>
        row.line.kind == Kind.Article && row.decision == Decision.Conflict && row.line.presence == BundlePlan.Presence.Live
      )
      .flatMap(row =>
        articles.right
          .find(_.line.foreign == row.line.foreign)
          .zip(articles.left.find(_.line.uid == row.line.uid))
          .map((right, left) => Pair(right = right, left = left, Pair.Situation.Concurrent))
      )
    val collisions = articles.right
      .sortBy(_.value.slug)
      .flatMap(right =>
        context.rows
          .find(_.line.foreign == right.line.foreign)
          .filter(row => row.decision == Decision.Insert || row.decision == Decision.FastForward)
          .flatMap(_ =>
            articles.left.find(left =>
              left.value.slug == right.value.slug && left.line.uid != right.line.uid && !context.input
                .tombstoned(left.line.uid)
            )
          )
          .map(left => Pair(right = right, left = left, Pair.Situation.Colliding))
      )
    conflicts ++ collisions

  private def outcome(pair: Pair): TextOutcome =
    val incoming = raw.find(_.line.foreign == pair.right.line.foreign).getOrElse(pair.right)
    ArticlePlan(
      local = pair.left.text,
      incoming = incoming.text,
      history.getOrElse(pair.left.line.uid, Vector.empty),
      versions.right.filter(_.article == pair.right.line.uid).map(_.body).toSet
    ).outcome
  private def kind(pair: Pair): PlanQuestions.Kind = pair.situation match
    case Pair.Situation.Concurrent => PlanQuestions.Kind.ChangedBothSides
    case Pair.Situation.Colliding  => PlanQuestions.Kind.ArticleDiverged
  private def issueId(pair: Pair): PlanQuestions.Id = PlanQuestions.Id.of(
    kind(pair),
    Kind.Article,
    right = Vector(pair.right.line.foreign),
    left = Vector(pair.left.line.uid),
    rightRev = pair.right.line.foreignRev,
    leftRev = pair.left.line.rev,
    PlanQuestions.Text("")
  )
  private def identical(pair: Pair): Boolean =
    pair.situation == Pair.Situation.Colliding && pair.left.value.body == pair.right.value.body && pair.left.value.title == pair.right.value.title
  private def automatic(pair: Pair): Boolean = !identical(pair) && (outcome(pair) match
    case TextOutcome.Same | TextOutcome.Keep | TextOutcome.Forward | TextOutcome.Merged(_, _) => true
    case TextOutcome.NoBase | TextOutcome.Conflict(_, _)                                      => false)

  private def bothLabels(context: PairQuestions): Map[Id[Record], PlanRelabels.Label] =
    var taken = labels.getOrElse(Kind.Article, Set.empty)
    val found = Map.newBuilder[Id[Record], PlanRelabels.Label]
    pairs(context).filterNot(automatic).foreach { pair =>
      val label = Text.fresh(pair.right.value.slug, context.input.manifest.instance, taken)
      taken += label
      found += pair.right.line.foreign -> label
    }
    found.result()

  private def issue(pair: Pair, both: PlanRelabels.Label): PlanQuestions.Issue =
    val same = identical(pair)
    val compared = outcome(pair)
    val digest = compared match
      case TextOutcome.Merged(_, digest)                                                  => Some(digest)
      case TextOutcome.Conflict(digest, _)                                                => Some(digest)
      case TextOutcome.Same | TextOutcome.Keep | TextOutcome.Forward | TextOutcome.NoBase => None
    val base = digest.flatMap(value =>
      history.getOrElse(pair.left.line.uid, Vector.empty).find(_.text.digest == value).map(_.text.body)
    )
    val incoming = raw.find(_.line.foreign == pair.right.line.foreign).getOrElse(pair.right)
    val options =
      if same then Vector(Alt.KeepLeft, Alt.Both) else Vector(Alt.KeepLeft, Alt.KeepRight, Alt.Both, Alt.File)
    PlanQuestions.Issue(
      issueId(pair),
      kind(pair),
      Kind.Article,
      if same then PlanQuestions.Severity.Default else PlanQuestions.Severity.Blocking,
      Text.title(pair.situation, compared, if same then Pair.Text.Same else Pair.Text.Different),
      left = Some(
        PlanQuestions.Side(
          pair.left.line.uid,
          pair.right.line.label,
          if same || pair.situation == Pair.Situation.Concurrent then Vector.empty
          else Text.description(pair.left.value)
        )
      ),
      right = Some(
        PlanQuestions.Side(
          pair.right.line.foreign,
          pair.right.line.label,
          if same || pair.situation == Pair.Situation.Concurrent then Vector.empty
          else Text.description(pair.right.value)
        )
      ),
      if same || pair.situation == Pair.Situation.Concurrent then Vector.empty else Vector(Text.both(both)),
      options,
      Option.when(same)(PlanQuestions.Choice(Alt.KeepLeft, None)),
      None,
      Option.when(!same)(
        PlanQuestions
          .Detail(Vector.empty, Some(Text.comparison(base, left = pair.left.value.body, right = incoming.value.body)))
      ),
      if pair.situation == Pair.Situation.Concurrent then Set(Alt.KeepLeft, Alt.KeepRight) else Set(Alt.KeepLeft)
    )

  def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] =
    val names = bothLabels(context)
    pairs(context).filterNot(automatic).map(pair => issue(pair, names(pair.right.line.foreign)))
  override def rowQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] =
    val handled = pairs(context).map(_.right.line.foreign).toSet
    super.rowQuestions(context).filterNot(_.right.exists(side => handled(side.uid)))

  def localized(
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, PlanRun] =
    def uid(value: Id[Record]): Id[Record] = mapped.getOrElse(value, value)
    for
      next <- articles.right.foldLeft[Either[Problems, Vector[Row]]](Right(Vector.empty)) { (done, row) =>
        for
          found <- done
          name <- Option
            .when(uid(row.line.uid) != row.line.uid)(uid(row.line.uid))
            .flatMap(labels.get)
            .fold[Either[Problems, Slug]](Right(row.value.slug))(value =>
              Slug.lift.parsed(value).left.map(_ => NonEmptyVector.one(Refused.Slug(value)))
            )
          changed <-
            if uid(row.line.uid) == row.line.uid && name == row.value.slug then Right(row)
            else encoding.article(row.value.modify(_.uid).using(uid).modify(_.slug).setTo(name), row.line)
        yield found :+ changed
      }
      nextVersions <- versions.right.foldLeft[Either[Problems, Vector[Version]]](Right(Vector.empty)) { (done, row) =>
        for
          found <- done
          changed <-
            if uid(row.line.uid) == row.line.uid && uid(row.article) == row.article then Right(row)
            else encoding.version(row, uid = uid(row.line.uid), article = uid(row.article))
        yield found :+ changed
      }
    yield this
      .modify(_.articles)
      .setTo(articles.modify(_.right).setTo(next))
      .modify(_.versions)
      .setTo(versions.modify(_.right).setTo(nextVersions))
      .modify(_.aliases)
      .setTo(aliases.modify(_.right).setTo(aliases.right.map(value => value.modify(_.articleUid).using(uid))))

  private def rewritten(body: Article.Body): Article.Body = ArticlePlan.Retarget(body, citekeys).result
  private def retained(raw: Row, uid: Id[Record]): PlanMerge.Version = PlanMerge.Version(
    uid,
    Diff3.Text.lift.carried(raw.value.body),
    raw.value.summary.map(PlanQuestions.Text.lift.carried(_)),
    Bundle.Time.lift.carried(raw.value.updated)
  )

  def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    val selected = pairs(context)
    val matched = selected.filter(automatic) ++ selected
      .filterNot(automatic)
      .sortBy(pair => Bundle.Cursor.lift.carried(issueId(pair)))(using Bundle.Cursor.codepoint)
    val names = bothLabels(context)
    val merged =
      matched.foldLeft[Either[Problems, (Vector[Row], PlanMerge)]](Right(articles.right -> PlanMerge.empty)) {
        (done, pair) =>
          val raw = this.raw.find(_.line.foreign == pair.right.line.foreign).getOrElse(pair.right)
          val choice = answers.decision(issueId(pair)).map(_.kind)
          val sameUid = pair.right.line.uid == pair.left.line.uid
          val compared = outcome(pair)
          val auto = automatic(pair)
          for
            previous <- done
            changed <-
              if auto && (compared == TextOutcome.Same || compared == TextOutcome.Keep) then
                encoding
                  .article(pair.left.value, pair.right.line)
                  .map(row =>
                    (
                      row,
                      PlanMerge.empty
                        .modify(_.overrides)
                        .setTo(Map(pair.right.line.foreign -> Decision.Kept))
                        .modify(_.information)
                        .setTo(Vector(Text.kept(pair.left.value.slug)))
                        .modify(_.effects.touch)
                        .setTo(Set(pair.left.line.uid))
                    )
                  )
              else if choice.contains(Alt.Both) then
                val name = names(pair.right.line.foreign)
                val nextUid = if sameUid then Text.copyUid(pair.right.line.foreign) else pair.right.line.uid
                for
                  slug <- Slug.lift.parsed(name).left.map(_ => NonEmptyVector.one(Refused.Slug(name)))
                  _ <- PlanRelabels.of(
                    labels.getOrElse(Kind.Article, Set.empty),
                    Vector(PlanRelabels.Rename(from = pair.right.line.label, to = name))
                  )
                  copy <- encoding.article(
                    pair.right.value
                      .modify(_.uid)
                      .setTo(nextUid)
                      .modify(_.slug)
                      .setTo(slug)
                      .modify(_.body)
                      .setTo(rewritten(raw.value.body)),
                    pair.right.line
                  )
                yield
                  val effect = PlanMerge.empty
                    .modify(_.effects.reviews)
                    .setTo(Vector(name))
                    .modify(_.effects.tally)
                    .setTo(Vector(PlanMerge.Count.ArticlesBoth))
                    .modify(_.renames)
                    .setTo(
                      Vector(
                        PlanMerge.Rename(
                          nextUid,
                          Kind.Article,
                          from = pair.right.line.label,
                          to = name,
                          PlanMerge.Side.Incoming
                        )
                      )
                    )
                  if sameUid then
                    (
                      pair.right,
                      effect
                        .modify(_.effects.copies)
                        .setTo(Vector(copy.line))
                        .modify(_.overrides)
                        .setTo(Map(pair.right.line.foreign -> Decision.Kept))
                    )
                  else (copy, effect.modify(_.effects.touch).setTo(Set(pair.right.line.uid)))
              else
                val mergedBody = compared match
                  case TextOutcome.Merged(body, _) if auto => Some(body)
                  case TextOutcome.Same | TextOutcome.Keep | TextOutcome.Forward | TextOutcome.NoBase |
                      TextOutcome.Merged(_, _) | TextOutcome.Conflict(_, _) =>
                    None
                val fold = auto || choice.contains(Alt.File) || choice.contains(Alt.KeepRight) && !sameUid
                if fold then
                  val fromFile = choice.contains(Alt.File)
                  val body = if fromFile then
                    answers.used
                      .find(_.issue == issueId(pair))
                      .flatMap(_.text)
                      .map(Article.Body.lift.carried(_))
                      .getOrElse(Article.Body(""))
                  else rewritten(mergedBody.getOrElse(raw.value.body))
                  val theirs = auto && compared == TextOutcome.Forward || choice.contains(Alt.KeepRight)
                  val value = if theirs then
                    pair.right.value
                      .modify(_.uid)
                      .setTo(pair.left.line.uid)
                      .modify(_.origin)
                      .setTo(pair.left.value.origin)
                      .modify(_.slug)
                      .setTo(pair.left.value.slug)
                      .modify(_.creator)
                      .setTo(pair.left.value.creator)
                      .modify(_.body)
                      .setTo(body)
                  else ArticlePlan.Fold(local = pair.left.value, incoming = pair.right.value, body).result
                  encoding
                    .article(value, pair.right.line)
                    .map(row =>
                      val count = if fromFile then PlanMerge.Count.ArticlesFromFile
                      else if theirs then PlanMerge.Count.ArticlesFastForward
                      else PlanMerge.Count.ArticlesThreeWay
                      val info = if fromFile || !auto then Vector.empty
                      else
                        Vector(if theirs then Text.forwarded(pair.left.value.slug)
                        else Text.merged(pair.left.value.slug))
                      val review = fromFile || mergedBody.nonEmpty || choice.contains(Alt.KeepRight)
                      (
                        row,
                        PlanMerge.empty
                          .modify(_.effects.snapshots)
                          .setTo(Set(pair.left.line.uid))
                          .modify(_.effects.versions)
                          .setTo(Vector(retained(raw, pair.left.line.uid)))
                          .modify(_.effects.reviews)
                          .setTo(Option.when(review)(pair.left.line.label).toVector)
                          .modify(_.effects.touch)
                          .setTo(Set(pair.left.line.uid))
                          .modify(_.effects.tally)
                          .setTo(Option.when(auto || fromFile)(count).toVector)
                          .modify(_.information)
                          .setTo(info)
                          .modify(_.overrides)
                          .setTo(
                            Option
                              .when(sameUid)(
                                pair.right.line.foreign -> (if !fromFile && row.line.rev == pair.left.line.rev then
                                                              Decision.Unchanged
                                                            else Decision.FastForward)
                              )
                              .toMap
                          )
                      )
                    )
                else
                  Right(
                    pair.right -> PlanMerge.empty
                      .modify(_.effects.reviews)
                      .setTo(Option.when(choice.contains(Alt.KeepRight))(pair.left.line.label).toVector)
                  )
          yield
            val (row, effect) = changed
            val folding = auto || choice.contains(Alt.File) || choice.contains(Alt.KeepRight) && !sameUid
            val folds =
              Option
                .when(folding && !sameUid)(PlanFolds.Fold(from = pair.right.line.foreign, to = pair.left.line.uid))
                .toVector
            val extra = effect
              .modify(_.folds)
              .using(_ ++ folds)
              .modify(_.replacements)
              .setTo(Vector(row.line))
              .modify(_.requirements)
              .setTo(
                Option
                  .when(
                    folding && (!sameUid || choice.contains(Alt.File) ||
                      auto && compared != TextOutcome.Same && compared != TextOutcome.Keep && compared != TextOutcome.Forward)
                  )(PlanMerge.Requirement.Merge(pair.right.line.foreign))
                  .toVector
              )
            previous._1.map(value =>
              if value.line.foreign == pair.right.line.foreign then row else value
            ) -> previous._2.followedBy(extra)
      }
    for
      previous <- merged
      relinked <- previous._1.foldLeft[Either[Problems, (Vector[Row], PlanMerge)]](Right(Vector.empty -> previous._2)) {
        (done, row) =>
          for
            found <- done
            next <-
              val planned = context.rows.find(_.line.foreign == row.line.foreign)
              val keepRight = matched
                .find(_.right.line.foreign == row.line.foreign)
                .exists(pair => answers.decision(issueId(pair)).exists(_.kind == Alt.KeepRight))
              if matched.exists(pair =>
                  pair.right.line.foreign == row.line.foreign && (automatic(pair) || answers
                    .decision(issueId(pair))
                    .exists(choice =>
                      choice.kind == Alt.Both || choice.kind == Alt.File
                    ) || keepRight && pair.left.line.uid != pair.right.line.uid)
                ) ||
                !planned.exists(row =>
                  row.decision == Decision.Insert || row.decision == Decision.FastForward || keepRight
                )
              then Right(row -> PlanMerge.empty)
              else
                val body = rewritten(row.value.body)
                if body == row.value.body then Right(row -> PlanMerge.empty)
                else
                  encoding
                    .article(row.value.modify(_.body).setTo(body), row.line)
                    .map(next =>
                      next -> PlanMerge.empty
                        .modify(_.effects.versions)
                        .setTo(
                          Vector(retained(raw.find(_.line.foreign == row.line.foreign).getOrElse(row), row.line.uid))
                        )
                        .modify(_.effects.touch)
                        .setTo(Set(row.line.uid))
                        .modify(_.replacements)
                        .setTo(Vector(next.line))
                    )
          yield (found._1 :+ next._1) -> found._2.followedBy(next._2)
      }
    yield
      val folded = relinked._2.folds.map(fold => fold.from -> fold.to).toMap
      val carried = aliases.right.map(value => value.modify(_.articleUid).using(uid => folded.getOrElse(uid, uid)))
      val omitted = carried.filter(value =>
        articles.left
          .find(_.value.slug == value.alias)
          .map(_.line.uid)
          .orElse(aliases.left.find(_.alias == value.alias).map(_.articleUid))
          .exists(uid => uid != value.articleUid && !context.input.tombstoned(uid))
      )
      PlanRun.Changed(
        this
          .modify(_.articles)
          .setTo(articles.modify(_.right).setTo(relinked._1))
          .modify(_.aliases)
          .setTo(aliases.modify(_.right).setTo(carried.filterNot(omitted.contains))),
        relinked._2.modify(_.notes).using(_ ++ omitted.map(value => Text.omitted(value.alias)))
      )

  override def projected: Either[Problems, Vector[PlanMerge.Entry]] =
    aliases.right.foldLeft[Either[Problems, Vector[PlanMerge.Entry]]](Right(Vector.empty)) { (done, alias) =>
      for
        found <- done
        next <- encoding.alias(alias)
      yield found :+ next
    }

object ResearchPlan:
  final case class Sides[A](right: Vector[A], left: Vector[A])
  final case class Row(value: Article, text: ArticlePlan.Text, line: BundlePlan.Line)
  final case class Version(article: Id[Record], body: Bundle.Digest, line: BundlePlan.Line)
  final private case class Pair(right: Row, left: Row, situation: Pair.Situation)
  private object Pair:
    enum Situation derives CanEqual:
      case Concurrent, Colliding
    enum Text derives CanEqual:
      case Same, Different
  trait Encoding:
    def article(value: Article, template: BundlePlan.Line): Either[Problems, Row]
    def version(value: Version, uid: Id[Record], article: Id[Record]): Either[Problems, Version]
    def alias(value: ArticleExchange.Alias): Either[Problems, PlanMerge.Entry]
  enum Refused extends Problem derives CanEqual:
    case Slug(value: PlanRelabels.Label)
    def outcome: Outcome = Outcome.Refused

  private object Text extends Newtype[String, Pure]:
    private def of(value: String): PlanQuestions.Text = PlanQuestions.Text.lift.carried(carry(value))
    def copyUid(uid: Id[Record]): Id[Record] =
      Id.of[Record](UUID.nameUUIDFromBytes(s"merge-both:${uid.toString}".getBytes(UTF_8)))
    def fresh(slug: Slug, instance: Bundle.Instance, taken: Set[PlanRelabels.Label]): PlanRelabels.Label =
      val from = instance.label
        .map(value => unwrap(lift.carried(value)).trim)
        .filter(_.nonEmpty)
        .getOrElse(instance.id.toString.take(8))
      val tag = from
        .replace('\\', '/')
        .split('/')
        .lastOption
        .map(file =>
          file
            .map(char => if char.isLetterOrDigit || char == '.' || char == '_' || char == '-' then char else '-')
            .mkString
            .replaceAll("^-+|-+$", "")
        )
        .filter(_.nonEmpty)
        .getOrElse("image.png")
        .toLowerCase(Locale.ROOT)
      @tailrec def free(index: BigInt): PlanRelabels.Label =
        val suffix = if index == 1 then "" else s"-${index.toString}"
        val name = PlanRelabels.Label.lift.carried(carry(s"${unwrap(lift.carried(slug))}-$tag$suffix"))
        if taken(name) then free(index + 1) else name
      free(BigInt(1))
    def both(label: PlanRelabels.Label): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(carry(s"both: the bundle's becomes ${unwrap(lift.carried(label))}"))
    def description(value: Article): Vector[PlanQuestions.Text] = Vector(
      PlanQuestions.Text.lift.carried(
        carry(s"\"${unwrap(lift.carried(value.title))}\" · ${unwrap(lift.carried(value.body)).length} characters")
      )
    )
    def title(situation: Pair.Situation, outcome: ArticlePlan.Outcome, same: Pair.Text): PlanQuestions.Text =
      val conflicts = outcome match
        case ArticlePlan.Outcome.Conflict(_, result) =>
          Some(Number.caption(result.transformInto[Diff3.Result].conflicts))
        case ArticlePlan.Outcome.Same | ArticlePlan.Outcome.Keep | ArticlePlan.Outcome.Forward |
            ArticlePlan.Outcome.NoBase | ArticlePlan.Outcome.Merged(_, _) =>
          None
      val count = conflicts.fold("")(value => unwrap(lift.carried(value)))
      val result = if same == Pair.Text.Same then "the same text was written on both sides"
      else
        situation match
          case Pair.Situation.Concurrent =>
            if conflicts.nonEmpty then s"changed on both sides since a common version: $count"
            else "changed on both sides since the last import (no common base kept)"
          case Pair.Situation.Colliding =>
            if conflicts.nonEmpty then s"one slug, two versions of the article: $count against their common version"
            else "two different articles under one slug (no common base)"
      PlanQuestions.Text.lift.carried(carry(result))
    def comparison(base: Option[Article.Body], left: Article.Body, right: Article.Body): PlanQuestions.Comparison =
      def body(value: Article.Body): Diff3.Text = Diff3.Text.lift.carried(value)
      def lines(value: Article.Body): Vector[Diff3.Line] =
        unwrap(lift.carried(value)).split("\n", -1).toVector.map(value => Diff3.Line.lift.carried(carry(value)))
      val result = base.fold(
        Diff3.Result(Vector(Diff3.Hunk.Conflict(Vector.empty, left = lines(left), right = lines(right))))
      )(value => Diff3(base = body(value), left = body(left), right = body(right)).result)
      PlanQuestions.Comparison(base.map(body), left = body(left), right = body(right), result)
    def kept(slug: Slug): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(s"article ${unwrap(lift.carried(slug))}: this collection's text already contains the bundle's — kept")
    )
    def forwarded(slug: Slug): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        s"article ${unwrap(lift.carried(slug))}: the bundle's text continues this collection's — taken (fast-forward)"
      )
    )
    def merged(slug: Slug): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        s"article ${unwrap(lift.carried(slug))}: changed on both sides, merged three-way without a conflict — queued for review"
      )
    )
    def omitted(slug: Slug): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(s"old slug ${unwrap(lift.carried(slug))}: names another article here — the bundle's is left out")
    )

    private object Number extends Newtype[Int, Pure]:
      def caption(value: Diff3.Conflicts): PlanQuestions.Text =
        val count = unwrap(lift.carried(value))
        Text.of(s"$count conflicting ${if count == 1 then "region" else "regions"}")
