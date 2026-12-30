package com.histmersion
package domain.library

import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.kernel.time.Period
import domain.library.citations.Edge
import domain.library.data.LibraryProtocol
import domain.library.findings.Finding
import domain.library.sources.Source
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Diff3,
  Fingerprint,
  Kind,
  MatchWeights,
  MergePlanner,
  MergeSettings,
  MinHash,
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
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class LibraryPlan(
    sources: LibraryPlan.Sides[Source.Matcher.Candidate],
    findings: LibraryPlan.Sides[LibraryPlan.Found],
    settings: MergeSettings,
    editions: Option[PlanQuestions.Editions],
    sketches: Map[Bundle.Digest, MinHash],
    bodies: Map[Bundle.Digest, Diff3.Text],
    encoding: LibraryPlan.Encoding,
    aliases: Vector[LibraryPlan.Alias] = Vector.empty,
    rawSources: Vector[Source.Matcher.Candidate] = Vector.empty,
    related: Vector[PlanMerge.Entry] = Vector.empty,
    override val fragments: Map[Bundle.Digest, Vector[Diff3.Text]] = Map.empty,
    override val relabels: Map[PlanRelabels.Label, PlanRelabels.Label] = Map.empty,
    rawAliases: Vector[LibraryPlan.Alias] = Vector.empty,
    override val skippedAliases: Set[PlanRelabels.Label] = Set.empty,
    citations: LibraryPlan.Sides[LibraryPlan.Citation] = LibraryPlan.Sides(right = Vector.empty, left = Vector.empty)
) extends PlanRun:
  import LibraryPlan.*
  import PlanQuestions.{Alternative as Alt, Kind as IssueKind}

  def owner: Contribution.Owner = LibraryProtocol.contribution.owner
  def foreign: Vector[BundlePlan.Line] = sources.right.map(_.line) ++ findings.right.map(_.line)
  def local: Vector[BundlePlan.Line] = sources.left.map(_.line) ++ findings.left.map(_.line)
  override def identities: Set[Id[Record]] = aliases.map(_.uid).toSet ++ citations.right.flatMap(_.identities)
  override def sketchesWanted(input: MergePlanner.Input): Set[Bundle.Digest] =
    val available = matchSides(input)
    Source.Matcher.sketchesWanted(right = available.right, left = available.left)
  override def projected: Either[Problems, Vector[PlanMerge.Entry]] = aliased(aliases)
  override def preview: Either[Problems, Vector[PlanMerge.Entry]] = aliased(
    (rawAliases ++ aliases).distinctBy(_.former)
  )
  private def aliased(values: Vector[Alias]): Either[Problems, Vector[PlanMerge.Entry]] =
    values
      .foldLeft[Either[Problems, Vector[PlanMerge.Entry]]](Right(Vector.empty)) { (done, alias) =>
        for
          found <- done
          next <- encoding.alias(alias)
        yield found :+ next
      }
      .flatMap { entries =>
        citations.right.foldLeft[Either[Problems, Vector[PlanMerge.Entry]]](Right(entries ++ related)) {
          (done, citation) =>
            for found <- done; next <- encoding.citation(citation) yield found :+ next
        }
      }
  def labels: Map[Kind, Set[PlanRelabels.Label]] = Map(
    Kind.Source -> ((sources.left ++ rawSources ++ sources.right)
      .flatMap(value => value.aliases + value.value.citekey)
      .map(PlanRelabels.Label.lift.carried(_))
      .toSet),
    Kind.Finding -> findings.left.map(_.line.label).toSet
  )

  private def replaced(lines: Vector[BundlePlan.Line]): Either[Problems, LibraryPlan] =
    for
      nextSources <- sources.right.foldLeft[Either[Problems, Vector[Source.Matcher.Candidate]]](Right(Vector.empty)) {
        (done, value) =>
          for
            found <- done
            next <- lines
              .find(_.foreign == value.line.foreign)
              .fold[Either[Problems, Source.Matcher.Candidate]](Right(value))(line => encoding.source(line, value))
          yield found :+ next
      }
      nextFindings <- findings.right.foldLeft[Either[Problems, Vector[Found]]](Right(Vector.empty)) { (done, value) =>
        for
          found <- done
          next <- lines
            .find(_.foreign == value.line.foreign)
            .fold[Either[Problems, Found]](Right(value))(line => encoding.finding(line, value))
        yield found :+ next
      }
    yield this
      .modify(_.sources)
      .setTo(sources.modify(_.right).setTo(nextSources))
      .modify(_.findings)
      .setTo(findings.modify(_.right).setTo(nextFindings))

  private def matcher: Source.Matcher = Source.Matcher(settings, sketches)
  private def matching(input: MergePlanner.Input): Source.Matcher.Matching =
    val available = matchSides(input)
    matcher.assigned(right = available.right, left = available.left, editions)
  private def matchSides(input: MergePlanner.Input): Sides[Source.Matcher.Candidate] =
    val occupied = sources.right.map(_.value.uid).toSet.intersect(sources.left.map(_.value.uid).toSet)
    Sides(
      right = sources.right.filter(value =>
        value.line.uid == value.line.foreign &&
          !occupied(value.value.uid) && !input.tombstoned(value.value.uid)
      ),
      left = sources.left.filterNot(value => occupied(value.value.uid) || input.tombstoned(value.value.uid))
    )
  private def issueId(kind: IssueKind, right: BundlePlan.Line, left: BundlePlan.Line): PlanQuestions.Id =
    PlanQuestions.Id.of(
      kind,
      right.kind,
      right = Vector(right.foreign),
      left = Vector(left.uid),
      rightRev = right.foreignRev,
      leftRev = left.rev,
      PlanQuestions.Text("")
    )
  private def gate(pair: Source.Matcher.Pair): Option[PlanQuestions.Id] =
    Option.when(pair.tier == Source.Matcher.Tier.Question)(
      issueId(IssueKind.SameWork, right = pair.right.line, left = pair.left.line)
    )
  def matches(input: MergePlanner.Input): Vector[SourcePair] = matching(input).pairs.map(pair =>
    SourcePair(
      right = pair.right.line.foreign,
      left = pair.left.line.uid,
      gate(pair),
      Text.basis(pair.compared),
      if pair.tier == Source.Matcher.Tier.Strong then SourcePair.Method.StrongKey else SourcePair.Method.Score,
      rightBody = pair.right.body,
      leftBody = pair.left.body,
      rightSide = Some(side(pair.right)),
      leftSide = Some(side(pair.left)),
      score = Some(pair.compared.score),
      rationale = pair.compared.strong.map(Text.strong) ++ pair.compared.parts.map(Text.part)
    )
  )

  private def side(candidate: Source.Matcher.Candidate): PlanQuestions.Side =
    PlanQuestions.Side(
      candidate.line.foreign,
      candidate.line.label,
      Text.description(candidate.value)
    )
  private def issue(
      kind: IssueKind,
      pair: Source.Matcher.Pair,
      title: PlanQuestions.Text,
      options: Vector[Alt],
      condition: Option[PlanQuestions.Condition],
      suggested: Option[PlanQuestions.Choice] = None,
      severity: PlanQuestions.Severity = PlanQuestions.Severity.Blocking,
      rationale: Vector[PlanQuestions.Text]
  ): PlanQuestions.Issue = PlanQuestions.Issue(
    issueId(kind, right = pair.right.line, left = pair.left.line),
    kind,
    Kind.Source,
    severity,
    title,
    left = Some(side(pair.left)),
    right = Some(side(pair.right)),
    rationale,
    options,
    suggested,
    condition,
    Some(PlanQuestions.Detail(Text.fields(left = pair.left, right = pair.right), None)),
    if kind == IssueKind.SameWork then Set(Alt.Both) else Set.empty
  )
  private def fields(
      pair: Source.Matcher.Pair,
      condition: Option[PlanQuestions.Condition]
  ): Vector[PlanQuestions.Issue] =
    val l = pair.left.value
    val r = pair.right.value
    val different = l.differing(r)
    val options = Vector(Alt.KeepLeft, Alt.KeepRight)
    val entries = Vector(
      (Source.Field.Doi, IssueKind.DoiDiffers, Text.doi(left = l.doi, right = r.doi)),
      (Source.Field.Year, IssueKind.YearDiffers, Text.year(left = l, right = r)),
      (Source.Field.Status, IssueKind.StatusDiffers, Text.status(left = l.status, right = r.status)),
      (Source.Field.Summary, IssueKind.SummaryDiffers, PlanQuestions.Text("summary differs")),
      (Source.Field.Notes, IssueKind.NotesDiffers, PlanQuestions.Text("notes differ")),
      (Source.Field.Period, IssueKind.PeriodDiffers, Text.period(left = l, right = r))
    ).flatMap { (field, kind, title) =>
      Option.when(different(field)) {
        val choices = if field == Source.Field.Summary || field == Source.Field.Notes then options :+ Alt.Concat
        else if field == Source.Field.Period then options :+ Alt.Hull
        else options
        val suggestion = field match
          case Source.Field.Year =>
            l.year
              .zip(r.year)
              .map((a, b) => PlanQuestions.Choice(if a.signed <= b.signed then Alt.KeepLeft else Alt.KeepRight, None))
          case Source.Field.Period => Some(PlanQuestions.Choice(Alt.Hull, None))
          case Source.Field.Title | Source.Field.Authors | Source.Field.Doi | Source.Field.Status |
              Source.Field.Summary | Source.Field.Notes | Source.Field.Body =>
            None
        val why = field match
          case Source.Field.Year =>
            Vector(PlanQuestions.Text("the suggestion keeps the earliest year (the first edition)"))
          case Source.Field.Doi => pair.compared.strong.map(key => Text.wrongDoi(key))
          case Source.Field.Title | Source.Field.Authors | Source.Field.Status | Source.Field.Summary |
              Source.Field.Notes | Source.Field.Period | Source.Field.Body =>
            Vector.empty
        issue(kind, pair, title, choices, condition, suggestion, rationale = why)
      }
    }
    entries ++ Vector(
      Option.when(pair.compared.concerns(Source.Matcher.Concern.Title))(
        issue(
          IssueKind.TitleDiffers,
          pair,
          PlanQuestions.Text("title differs"),
          options,
          condition,
          rationale = Vector(Text.here(l.title), Text.bundle(r.title))
        )
      ),
      Option.when(pair.compared.authors == Fingerprint.AuthorAgreement.Disjoint)(
        issue(
          IssueKind.AuthorsDiffers,
          pair,
          PlanQuestions.Text("no author in common"),
          options,
          condition,
          rationale = Vector(Text.hereAuthors(l.authors), Text.bundleAuthors(r.authors))
        )
      ),
      pair.right.body.zip(pair.left.body).filter((a, b) => a != b).map { (a, b) =>
        issue(
          IssueKind.BodyDiffers,
          pair,
          Text.body(sketches.get(a).zip(sketches.get(b)).map((a, b) => a.similarity(b))),
          options,
          condition,
          Some(PlanQuestions.Choice(Alt.KeepLeft, None)),
          PlanQuestions.Severity.Default,
          Vector(
            PlanQuestions
              .Text("by default this collection's body stays; keep-right takes the bundle's (and its figures)")
          )
        )
      }
    ).flatten

  private def collision(
      right: Source.Matcher.Candidate,
      condition: Option[PlanQuestions.Condition]
  ): Option[PlanQuestions.Issue] =
    sources.left.find(left => left.value.citekey == right.value.citekey || left.aliases(right.value.citekey)).map {
      left =>
        val alias = left.value.citekey != right.value.citekey
        val pair = Source.Matcher.Pair(
          right = right,
          left = left,
          matcher.evidence(right = right, left = left),
          Source.Matcher.Tier.Question,
          Set.empty,
          Vector.empty
        )
        val taken = (sources.left ++ sources.right).flatMap(value => value.aliases + value.value.citekey).toSet
        issue(
          IssueKind.CitekeyCollision,
          pair,
          if alias then Text.alias(right.value.citekey) else Text.collision(pair.compared),
          if alias then Vector(Alt.RenameRight) else Vector(Alt.RenameRight, Alt.RenameLeft),
          condition,
          Source.Title
            .renameSuggestion(right.value.title, right.value.citekey, taken)
            .map(key => PlanQuestions.Choice(Alt.RenameRight, Some(PlanRelabels.Label.lift.carried(key)))),
          rationale = if alias then
            Vector(PlanQuestions.Text("rename-left cannot free an old citekey: the bundle's source takes a new one"))
          else Vector.empty
        )
    }

  def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] =
    val pairs = matching(context.input).pairs
    val gates = pairs.filter(_.tier == Source.Matcher.Tier.Question).map { pair =>
      val suggestion = Option.when(summon[Ordering[MatchWeights.Weight]].gteq(pair.compared.score, settings.autoMerge))(
        PlanQuestions.Choice(Alt.Map, Some(pair.left.line.label))
      )
      issue(
        IssueKind.SameWork,
        pair,
        Text.sameWork(pair),
        Vector(Alt.Map, Alt.Both),
        None,
        suggestion,
        rationale = pair.compared.strong.map(Text.strong) ++ pair.compared.parts.map(Text.part) ++
          pair.alsoLike.take(3).map(Text.alternative)
      )
    }
    gates ++ sources.right.flatMap { right =>
      context.fates.get(right.line.foreign).toVector.flatMap {
        case SourceFate.Auto(_) =>
          pairs.find(_.right.line.foreign == right.line.foreign).toVector.flatMap(fields(_, None))
        case SourceFate.Gate(_, id) =>
          pairs
            .find(_.right.line.foreign == right.line.foreign)
            .toVector
            .flatMap(fields(_, Some(PlanQuestions.Condition(id, Alt.Map)))) ++
            collision(right, Some(PlanQuestions.Condition(id, Alt.Both)))
        case SourceFate.New                             => collision(right, None).toVector
        case SourceFate.Same(_, _) | SourceFate.Deleted => Vector.empty
      }
    } ++ aliasQuestions(context).map(_._2)

  private def owned(pair: Source.Matcher.Pair): Vector[Finding.Match] =
    val existing = findings.left.map(_.value.uid).toSet
    Finding.matches(
      left = findings.left.filter(_.line.source.contains(pair.left.line.uid)).map(_.value),
      right = findings.right
        .filter(value => value.line.source.contains(pair.right.line.uid) && !existing(value.value.uid))
        .map(_.value),
      within = Finding.Kilometres.lift.carried(settings.findingWithinKm),
      near = settings.findingNearAtLeast
    )

  private def aliasQuestions(context: PairQuestions): Vector[(Alias, PlanQuestions.Issue)] =
    aliases.filterNot(alias => removed(alias, context)).flatMap { alias =>
      sources.left
        .find(left =>
          !context.input.tombstoned(left.line.uid) &&
            (left.value.citekey == alias.former || left.aliases(alias.former))
        )
        .toVector
        .flatMap { left =>
          val offered = rawSources
            .find(_.line.foreign == alias.foreign)
            .orElse(sources.right.find(_.line.foreign == alias.foreign))
          val ownership = if left.value.citekey == alias.former then Ownership.Current else Ownership.Former
          def conflict(
              target: Id[Record],
              condition: Option[PlanQuestions.Condition]
          ): Option[(Alias, PlanQuestions.Issue)] =
            Option.when(target != left.line.uid) {
              alias -> PlanQuestions.Issue(
                PlanQuestions.Id.of(
                  IssueKind.AliasConflict,
                  Kind.Source,
                  right = Vector(alias.foreign),
                  left = Vector(left.line.uid),
                  rightRev = BundlePlan.Rev(""),
                  leftRev = BundlePlan.Rev(""),
                  PlanQuestions.Text.lift.carried(alias.former)
                ),
                IssueKind.AliasConflict,
                Kind.Source,
                PlanQuestions.Severity.Blocking,
                Text.aliasConflict(alias, offered, left, ownership),
                left = Some(side(left)),
                right = offered.map(side),
                Vector(PlanQuestions.Text("keep-left drops the bundle's old citekey; this collection's meaning stays")),
                if ownership == Ownership.Current then Vector(Alt.KeepLeft) else Vector(Alt.KeepLeft, Alt.KeepRight),
                Some(PlanQuestions.Choice(Alt.KeepLeft, None)),
                condition,
                offered.map(right => PlanQuestions.Detail(Text.fields(left = left, right = right), None)),
                Set(Alt.KeepLeft)
              )
            }
          context.fates.get(alias.foreign) match
            case Some(SourceFate.Same(uid, _))     => conflict(uid, None).toVector
            case Some(SourceFate.Auto(pair))       => conflict(pair.left, None).toVector
            case Some(SourceFate.Gate(pair, gate)) =>
              val mapped = conflict(pair.left, Some(PlanQuestions.Condition(gate, Alt.Map)))
              val separate = conflict(alias.uid, Some(PlanQuestions.Condition(gate, Alt.Both)))
              (mapped, separate) match
                case (Some(first), Some(_)) => Vector(first._1 -> first._2.modify(_.condition).setTo(None))
                case (one, other)           => one.toVector ++ other
            case Some(SourceFate.New) | None => conflict(alias.uid, None).toVector
            case Some(SourceFate.Deleted)    => Vector.empty
        }
    }

  private def removed(alias: Alias, context: PairQuestions): Boolean = context.input.removedAliases
    .get(PlanRelabels.Label.lift.carried(alias.former))
    .exists(time => summon[Ordering[Bundle.Time]].gteq(time, alias.created))

  private def near(
      pair: Source.Matcher.Pair,
      right: Finding,
      left: Finding,
      score: Finding.Similarity
  ): Option[PlanQuestions.Issue] =
    findings.right.find(_.value.uid == right.uid).zip(findings.left.find(_.value.uid == left.uid)).map { (r, l) =>
      PlanQuestions.Issue(
        issueId(IssueKind.FindingNearDuplicate, right = r.line, left = l.line),
        IssueKind.FindingNearDuplicate,
        Kind.Finding,
        PlanQuestions.Severity.Default,
        Text.near(score),
        left = Some(PlanQuestions.Side(left.uid, l.line.label, Vector(PlanQuestions.Text.lift.carried(left.claim)))),
        right = Some(PlanQuestions.Side(right.uid, r.line.label, Vector(PlanQuestions.Text.lift.carried(right.claim)))),
        Vector(PlanQuestions.Text("by default both are kept; merge makes them one finding")),
        Vector(Alt.Both, Alt.Merge),
        Some(PlanQuestions.Choice(Alt.Both, None)),
        gate(pair).map(PlanQuestions.Condition(_, Alt.Map)),
        Some(PlanQuestions.Detail(Text.findingFields(left = left, right = right), None)),
        Set.empty
      )
    }

  def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] =
    matching(context.input).pairs.flatMap { pair =>
      context.fates.get(pair.right.line.foreign).toVector.flatMap {
        case SourceFate.Auto(_) | SourceFate.Gate(_, _) =>
          owned(pair).flatMap {
            case Finding.Match.Near(right, left, score)                => near(pair, right = right, left = left, score)
            case Finding.Match.Same(_, _) | Finding.Match.Unmatched(_) => None
          }
        case SourceFate.Same(_, _) | SourceFate.Deleted | SourceFate.New => Vector.empty
      }
    }
  override def rowQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] =
    super.rowQuestions(context).map { issue =>
      val detail = for
        left <- issue.left.flatMap(side => sources.left.find(_.line.uid == side.uid))
        right <- issue.right.flatMap(side => sources.right.find(_.line.foreign == side.uid))
      yield PlanQuestions.Detail(Text.fields(left = left, right = right), None)
      issue.modify(_.detail).setTo(detail.orElse(issue.detail))
    }

  override def checked(issue: PlanQuestions.Issue, choice: PlanQuestions.Choice): Option[Either[Problems, Unit]] =
    if issue.entity != Kind.Source then None
    else
      choice.kind match
        case Alt.Map =>
          Some(
            if choice.argument.exists(label =>
                Vector(issue.left, issue.right).flatten.exists(_.label == label) &&
                  sources.left
                    .filter(value =>
                      value.line.label == label || value.aliases
                        .exists(key => PlanRelabels.Label.lift.carried(key) == label)
                    )
                    .forall(value => issue.left.exists(_.uid == value.line.uid))
              )
            then Right(())
            else Left(NonEmptyVector.one(Refused.Mapping(issue.id)))
          )
        case Alt.RenameLeft | Alt.RenameRight =>
          Some(choice.argument.flatMap(Citekey.lift.parsed(_).toOption) match
            case None => Left(NonEmptyVector.one(Refused.Citekey(issue.id)))
            case Some(key)
                if (sources.left ++ sources.right).exists(value => value.value.citekey == key || value.aliases(key)) =>
              Left(NonEmptyVector.one(Refused.Taken(issue.id)))
            case Some(_) => Right(()))
        case Alt.Both | Alt.KeepLeft | Alt.KeepRight | Alt.Concat | Alt.Hull | Alt.File | Alt.Merge |
            Alt.KeepUnanchored | Alt.Drop =>
          None

  def localized(
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, PlanRun] =
    val nextSources = sources.right.foldLeft[Either[Problems, Vector[Source.Matcher.Candidate]]](Right(Vector.empty)) {
      (done, candidate) =>
        val uid = mapped.getOrElse(candidate.value.uid, candidate.value.uid)
        val citekey = Option
          .when(uid != candidate.value.uid)(uid)
          .flatMap(labels.get)
          .flatMap(Citekey.lift.parsed(_).toOption)
          .getOrElse(candidate.value.citekey)
        for
          found <- done
          next <-
            if uid == candidate.value.uid && citekey == candidate.value.citekey then Right(candidate)
            else encoding.source(candidate.value.modify(_.uid).setTo(uid).modify(_.citekey).setTo(citekey), candidate)
        yield found :+ next
    }
    for
      incoming <- nextSources
      sourceKeys = sources.left.map(value => value.line.uid -> value.value.citekey).toMap ++
        incoming.map(value => value.line.uid -> value.value.citekey)
      nextFindings <- findings.right.foldLeft[Either[Problems, Vector[Found]]](Right(Vector.empty)) { (done, finding) =>
        val source = finding.line.source.map(uid => mapped.getOrElse(uid, uid))
        val preferred = mapped
          .get(finding.value.uid)
          .filter(_ != finding.value.uid)
          .flatMap(labels.get)
          .flatMap(Finding.Id.lift.parsed(_).toOption)
        val key = preferred.flatMap(Finding.Id.source).orElse(source.flatMap(sourceKeys.get))
        val value = finding.value.modify(_.uid).using(uid => mapped.getOrElse(uid, uid))
        val renamed = key.fold(value)(key =>
          value
            .modify(_.citekey)
            .setTo(key)
            .modify(_.id)
            .using(id => id.renamed(from = value.citekey, to = key).getOrElse(id))
        )
        val localized = preferred.fold(renamed)(id => renamed.modify(_.id).setTo(id))
        for
          found <- done
          next <-
            if !mapped.contains(finding.value.uid) && source == finding.line.source &&
              key.forall(_ == finding.value.citekey)
            then Right(finding)
            else encoding.finding(localized, finding, source)
        yield found :+ next
      }
      nextRelated <- related.foldLeft[Either[Problems, Vector[PlanMerge.Entry]]](Right(Vector.empty)) { (done, entry) =>
        for
          found <- done
          next <- encoding.related(entry, mapped)
        yield found :+ next
      }
    yield this
      .modify(_.sources)
      .setTo(sources.modify(_.right).setTo(incoming))
      .modify(_.findings)
      .setTo(findings.modify(_.right).setTo(nextFindings))
      .modify(_.aliases)
      .setTo(aliases.map(alias => alias.modify(_.uid).using(uid => mapped.getOrElse(uid, uid))))
      .modify(_.related)
      .setTo(nextRelated)
      .modify(_.rawAliases)
      .setTo(rawAliases.map(alias => alias.modify(_.uid).using(uid => mapped.getOrElse(uid, uid))))
      .modify(_.citations)
      .setTo(citations.modify(_.right).using(_.map(_.localized(mapped))))

  def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    Right(PlanRun.Changed(this, PlanMerge.empty))

  def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(this)

  def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    val sourceMerges = matching(context.input).pairs.foldLeft[Either[Problems, PlanMerge]](Right(PlanMerge.empty)) {
      (done, pair) =>
        val selected = gate(pair).flatMap(answers.decision)
        val active = context.fates.get(pair.right.line.foreign).exists {
          case SourceFate.Auto(_) | SourceFate.Gate(_, _)                  => true
          case SourceFate.Same(_, _) | SourceFate.Deleted | SourceFate.New => false
        }
        val accepted = active && (pair.tier != Source.Matcher.Tier.Question || selected.exists(_.kind == Alt.Map))
        if !accepted then done
        else
          val key =
            selected.flatMap(_.argument).flatMap(Citekey.lift.parsed(_).toOption).getOrElse(pair.left.value.citekey)
          val resolved = fields(pair, gate(pair).map(PlanQuestions.Condition(_, Alt.Map))).flatMap { issue =>
            answers.decision(issue.id).flatMap { choice =>
              val field = issue.kind match
                case IssueKind.DoiDiffers     => Some(Source.Field.Doi)
                case IssueKind.YearDiffers    => Some(Source.Field.Year)
                case IssueKind.StatusDiffers  => Some(Source.Field.Status)
                case IssueKind.TitleDiffers   => Some(Source.Field.Title)
                case IssueKind.AuthorsDiffers => Some(Source.Field.Authors)
                case IssueKind.SummaryDiffers => Some(Source.Field.Summary)
                case IssueKind.NotesDiffers   => Some(Source.Field.Notes)
                case IssueKind.PeriodDiffers  => Some(Source.Field.Period)
                case IssueKind.BodyDiffers    => Some(Source.Field.Body)
                case IssueKind.SameWork | IssueKind.CitekeyCollision | IssueKind.ChangedBothSides |
                    IssueKind.DeletedThereChangedHere | IssueKind.ArticleDiverged | IssueKind.LabelTaken |
                    IssueKind.AliasConflict | IssueKind.FindingNearDuplicate | IssueKind.AttestationUnanchored |
                    IssueKind.PlaceDiffers | IssueKind.NamedPeriodDiffers | IssueKind.GoalPlanDiffers =>
                  None
              val decision = choice.kind match
                case Alt.KeepLeft  => Some(Source.Choice.Left)
                case Alt.KeepRight => Some(Source.Choice.Right)
                case Alt.Concat    => Some(Source.Choice.Concat)
                case Alt.Hull      => Some(Source.Choice.Hull)
                case Alt.Map | Alt.Both | Alt.RenameLeft | Alt.RenameRight | Alt.File | Alt.Merge | Alt.KeepUnanchored |
                    Alt.Drop =>
                  None
              field.zip(decision)
            }
          }.toMap
          val choices = if pair.left.body.isEmpty && pair.right.body.nonEmpty then
            resolved.updated(Source.Field.Body, Source.Choice.Right)
          else resolved
          val isbns = Fingerprint.Text
            .names(
              left = pair.left.isbns.map(Fingerprint.Text.lift.carried(_)),
              right = pair.right.isbns.map(Fingerprint.Text.lift.carried(_))
            )
            .map(Source.Isbn.lift.carried(_))
            .sorted(using Source.Isbn.codepoint)
          for
            previous <- done
            replacement <- encoding.folded(
              pair.left.value.folded(pair.right.value, key, choices),
              left = pair.left,
              right = pair.right.modify(_.isbns).setTo(isbns),
              if choices.get(Source.Field.Body).contains(Source.Choice.Right) then Encoding.Body.Right
              else Encoding.Body.Left
            )
            owned <- ownedMerged(pair, key, answers, previous)
          yield previous
            .followedBy(owned)
            .followedBy(
              PlanMerge.empty
                .modify(_.effects.tally)
                .setTo(
                  Vector(PlanMerge.Count.SourcesMerged) ++
                    Option.when(pair.tier != Source.Matcher.Tier.Strong)(PlanMerge.Count.SourcesByScore)
                )
                .modify(_.folds)
                .setTo(Vector(PlanFolds.Fold(from = pair.right.line.foreign, to = pair.left.line.uid)))
                .modify(_.replacements)
                .setTo(Vector(replacement.line))
            )
    }
    val omitted = aliasQuestions(context).collect {
      case (alias, issue) if answers.decision(issue.id).exists(_.kind == Alt.KeepLeft) => alias.former
    }.toSet ++ aliases.filter(removed(_, context)).map(_.former)
    val notes = aliases
      .filter(removed(_, context))
      .sortBy(_.former)
      .flatMap(alias =>
        context.input.removedAliases
          .get(PlanRelabels.Label.lift.carried(alias.former))
          .map(time => encoding.removed(alias, time))
      )
    sourceMerges
      .flatMap(renamedMerged(answers, _))
      .map(_.modify(_.notices).using(confidenceNotices(context) ++ _))
      .flatMap(relabelFindings(context, _))
      .map(_.modify(_.notes).using(_ ++ notes))
      .flatMap(merge =>
        replaced(merge.replacements).map(next =>
          val held =
            next
              .modify(_.rawAliases)
              .setTo(if rawAliases.nonEmpty then rawAliases else aliases)
              .modify(_.skippedAliases)
              .setTo(omitted.map(PlanRelabels.Label.lift.carried(_)))
              .modify(_.aliases)
              .using(
                _.filterNot(alias =>
                  omitted(alias.former) || context.fates.get(alias.foreign).contains(SourceFate.Deleted)
                )
              )
          val offered = if rawSources.nonEmpty then rawSources else sources.right
          val relabels = offered.flatMap { raw =>
            val current = held.sources.right.find(_.line.foreign == raw.line.foreign).map(_.value.citekey)
            val key = context.fates.get(raw.line.foreign) match
              case Some(SourceFate.Same(uid, _))
                  if !context.rows.exists(row =>
                    row.line.foreign == raw.line.foreign &&
                      (row.decision == BundlePlan.Decision.Insert || row.decision == BundlePlan.Decision.FastForward)
                  ) =>
                sources.left.find(_.line.uid == uid).map(_.value.citekey).orElse(current)
              case Some(
                    SourceFate.Same(_, _) | SourceFate.Auto(_) | SourceFate.Gate(_, _) | SourceFate.Deleted |
                    SourceFate.New
                  ) | None =>
                current
            key
              .filter(_ != raw.value.citekey)
              .map(value =>
                PlanRelabels.Label.lift.carried(raw.value.citekey) -> PlanRelabels.Label.lift.carried(value)
              )
          }.toMap
          referencesMerged(held.modify(_.relabels).setTo(relabels), merge)
        )
      )

  private def referencesMerged(next: LibraryPlan, merge: PlanMerge): PlanRun.Changed =
    val targets = merge.folds.map(_.to).toSet
    val mapped = merge.folds.map(value => value.from -> value.to).toMap
    val joined = (next.citations.right.map(_.localized(mapped)) ++ next.citations.left.filter(value =>
      targets(value.source)
    )).distinct.sorted(using Citation.listed)
    val loops = joined.filter(value => value.target == Citation.Target.Record(value.source))
    val present = (sources.left ++ sources.right ++ next.sources.right)
      .flatMap(value => Vector(value.value.uid, value.line.uid, value.line.foreign))
      .toSet ++ targets
    val stranded = next.citations.right
      .map(_.localized(mapped))
      .flatMap(value =>
        value.target match
          case Citation.Target.Record(uid) => Option.when(!present(uid))(value -> uid)
          case Citation.Target.Name(_)     => None
      )
    val citing = (sources.left ++ sources.right ++ next.sources.right)
      .flatMap(value => Vector(value.value.uid -> value.value.citekey, value.line.foreign -> value.value.citekey))
      .toMap
    val retained = joined.filterNot(loops.contains)
    val grown =
      targets.filter(uid => retained.filter(_.source == uid).toSet != next.citations.left.filter(_.source == uid).toSet)
    val writes = merge.replacements
      .filter(line => line.kind == Kind.Source && grown(line.uid))
      .map(line => line.foreign -> BundlePlan.Decision.FastForward)
      .toMap
    oldNames(
      next.modify(_.citations.right).setTo(retained),
      merge
        .modify(_.overrides)
        .using(_ ++ writes)
        .modify(_.notices)
        .using(_ ++ loops.map(value => Text.selfLoop(value.kind)))
        .modify(_.notes)
        .using(_ ++ stranded.map((value, uid) => Text.stranded(value, uid, citing.get(value.source))))
        .modify(_.effects.tally)
        .using(_ ++ Vector.fill(loops.size)(PlanMerge.Count.SelfLoopsDropped))
    )

  private def confidenceNotices(context: PairQuestions): Vector[PlanQuestions.Text] =
    val pairs = matching(context.input).pairs.map(pair => pair.right.line.foreign -> pair).toMap
    sources.right.flatMap(right =>
      pairs.get(right.line.foreign).toVector.flatMap(owned).collect {
        case Finding.Match.Same(right, left)
            if right.confidence.nonEmpty && left.confidence.nonEmpty && right.confidence != left.confidence =>
          Text.cautious(left = left.id, right = right.id)
      }
    )

  private def relabelFindings(context: PairQuestions, previous: PlanMerge): Either[Problems, PlanMerge] =
    val colliding = sources.right
      .filter(right =>
        context.fates.get(right.line.foreign).exists {
          case SourceFate.New | SourceFate.Gate(_, _)                          => true
          case SourceFate.Same(_, _) | SourceFate.Deleted | SourceFate.Auto(_) => false
        } && sources.left.exists(left => left.value.citekey == right.value.citekey || left.aliases(right.value.citekey))
      )
      .map(_.line.uid)
      .toSet
    var taken = findings.left.map(_.value.id).toSet ++ previous.replacements
      .filter(_.kind == Kind.Finding)
      .flatMap(line => Finding.Id.lift.parsed(line.label).toOption)
    context.rows
      .filter(row =>
        row.line.kind == Kind.Finding && row.decision == BundlePlan.Decision.Insert &&
          !previous.replacements.exists(_.foreign == row.line.foreign) && !row.line.source.exists(colliding)
      )
      .foldLeft[Either[Problems, PlanMerge]](Right(previous)) { (done, row) =>
        val offered = findings.right.find(_.line.foreign == row.line.foreign)
        val collision = offered.filter(right =>
          findings.left.exists(left => left.value.id == right.value.id && left.value.uid != right.value.uid)
        )
        collision.fold(done) { right =>
          for
            accumulated <- done
            key <- Finding.Id.source(right.value.id).toRight(NonEmptyVector.one(Refused.Finding(right.line.foreign)))
            id <- Finding.Id
              .following(key, taken, Finding.Count(1))
              .headOption
              .toRight(NonEmptyVector.one(Refused.Finding(right.line.foreign)))
            next <- encoding.finding(right.value.modify(_.id).setTo(id), right, right.line.source)
          yield
            taken += id
            accumulated
              .modify(_.replacements)
              .using(_ :+ next.line)
              .modify(_.notices)
              .using(_ :+ Text.renumbered(from = right.value.id, to = id))
              .modify(_.requirements)
              .using(
                _ :+ PlanMerge.Requirement.Renumber(
                  Kind.Finding,
                  from = PlanRelabels.Label.lift.carried(right.value.id),
                  to = PlanRelabels.Label.lift.carried(id)
                )
              )
        }
      }

  private def oldNames(next: LibraryPlan, merge: PlanMerge): PlanRun.Changed =
    val offered = if rawSources.nonEmpty then rawSources else sources.right
    val foldedIds = merge.folds.map(_.from).toSet
    val current = next.sources.right.map(value => value.line.foreign -> value).toMap
    val folded =
      offered.filter(raw => foldedIds(raw.line.foreign)).flatMap(raw => current.get(raw.line.foreign).map(raw -> _))
    val primary = sources.left.map(_.value.citekey).toSet ++ next.sources.right.map(_.value.citekey)
    val owners = sources.left
      .sortWith((one, other) => one.line.uid.precedes(other.line.uid))
      .flatMap(value => value.aliases.map(_ -> value.line.uid))
      .toMap
    val added = folded.collect {
      case (raw, current)
          if raw.value.citekey != current.value.citekey && !primary(raw.value.citekey) &&
            owners.get(raw.value.citekey).forall(_ == current.value.uid) && !aliases.exists(
              _.former == raw.value.citekey
            ) =>
        Alias(
          raw.value.citekey,
          foreign = raw.line.foreign,
          uid = current.value.uid,
          Bundle.Time.lift.carried(raw.value.updated)
        )
    }
    val live = sources.left.map(value => value.value.citekey -> value.line.uid).toMap
    val notices = folded.flatMap { (raw, current) =>
      live
        .get(raw.value.citekey)
        .orElse(owners.get(raw.value.citekey))
        .filter(_ != current.value.uid)
        .flatMap(uid => sources.left.find(_.line.uid == uid))
        .map(owner => Text.keptName(raw = raw, current = current, owner = owner))
    }
    val handovers = folded.count((_, current) =>
      sources.left.find(_.line.uid == current.line.uid).exists(_.value.citekey != current.value.citekey)
    )
    PlanRun.Changed(
      next.modify(_.aliases).using(_ ++ added),
      merge
        .modify(_.information)
        .using(_ ++ notices)
        .modify(_.effects.tally)
        .using(_ ++ Vector.fill(added.size + handovers)(PlanMerge.Count.Aliases))
    )

  private def ownedMerged(
      pair: Source.Matcher.Pair,
      key: Citekey,
      answers: PlanQuestions.Result,
      previous: PlanMerge
  ): Either[Problems, PlanMerge] =
    var taken = (findings.left.map(_.value.id) ++ previous.replacements
      .filter(_.kind == Kind.Finding)
      .flatMap(line => Finding.Id.lift.parsed(line.label).toOption)).toSet
    owned(pair).foldLeft[Either[Problems, PlanMerge]](Right(PlanMerge.empty)) { (done, matched) =>
      val (right, local) = matched match
        case Finding.Match.Same(right, left)        => (right, Some(left))
        case Finding.Match.Near(right, left, score) =>
          (
            right,
            Option.when(
              near(pair, right = right, left = left, score).exists(issue =>
                answers
                  .decision(issue.id)
                  .exists(_.kind == Alt.Merge)
              )
            )(left)
          )
        case Finding.Match.Unmatched(right) => (right, None)
      val incoming = findings.right.find(_.value.uid == right.uid)
      for
        accumulated <- done
        template <- incoming.toRight(NonEmptyVector.one(Refused.Finding(right.uid)))
        id <- local
          .fold(Finding.Id.following(key, taken, Finding.Count(1)).headOption)(value =>
            Some(value.id.renamed(from = value.citekey, to = key).getOrElse(value.id))
          )
          .toRight(NonEmptyVector.one(Refused.Finding(right.uid)))
        value = local.fold(right)(_.folded(right)).modify(_.id).setTo(id).modify(_.citekey).setTo(key)
        next <- encoding.finding(value, template, Some(pair.left.line.uid))
      yield
        taken += id
        val folds = local.toVector.map(left => PlanFolds.Fold(from = template.line.foreign, to = left.uid))
        accumulated.followedBy(
          PlanMerge.empty
            .modify(_.effects.tally)
            .setTo(Vector.fill(folds.size)(PlanMerge.Count.FindingsMerged))
            .modify(_.folds)
            .setTo(folds)
            .modify(_.replacements)
            .setTo(Vector(next.line))
        )
    }

  private def renamedMerged(
      answers: PlanQuestions.Result,
      previous: PlanMerge
  ): Either[Problems, PlanMerge] =
    answers.issues.filter(_.condition.isEmpty).foldLeft[Either[Problems, PlanMerge]](Right(previous)) {
      (done, resolved) =>
        val rename = for
          decision <- resolved.decision
          argument <- decision.choice.argument
          key <- Citekey.lift.parsed(argument).toOption
          side <- decision.choice.kind match
            case Alt.RenameLeft  => resolved.issue.left
            case Alt.RenameRight => resolved.issue.right
            case Alt.Map | Alt.Both | Alt.KeepLeft | Alt.KeepRight | Alt.Concat | Alt.Hull | Alt.File | Alt.Merge |
                Alt.KeepUnanchored | Alt.Drop =>
              None
          candidate <- (sources.right ++ sources.left).find(_.line.uid == side.uid)
        yield (candidate, key)
        rename.fold(done) { (candidate, key) =>
          for
            accumulated <- done
            next <- encoding.source(candidate.value.modify(_.citekey).setTo(key), candidate)
            childRows <- findings.right
              .filter(_.line.source.contains(candidate.line.uid))
              .foldLeft[Either[Problems, Vector[BundlePlan.Line]]](Right(Vector.empty)) { (done, child) =>
                for
                  found <- done
                  next <- encoding.finding(
                    child.value
                      .modify(_.citekey)
                      .setTo(key)
                      .modify(_.id)
                      .using(id => id.renamed(from = candidate.value.citekey, to = key).getOrElse(id)),
                    child,
                    child.line.source
                  )
                yield found :+ next.line
              }
          yield
            val renames = Vector(
              PlanMerge
                .Rename(
                  candidate.line.uid,
                  Kind.Source,
                  from = candidate.line.label,
                  PlanRelabels.Label.lift.carried(key),
                  if resolved.decision.exists(_.choice.kind == Alt.RenameLeft) then PlanMerge.Side.Local
                  else PlanMerge.Side.Incoming
                )
            )
            accumulated.followedBy(
              PlanMerge.empty
                .modify(_.effects.tally)
                .setTo(Vector(PlanMerge.Count.SourcesRenamed))
                .modify(_.renames)
                .setTo(renames)
                .modify(_.replacements)
                .setTo(Vector(next.line) ++ childRows)
            )
        }
    }

object LibraryPlan:
  final case class Citation(source: Id[Record], target: Citation.Target, kind: Citation.Kind) derives CanEqual:
    def identities: Vector[Id[Record]] = Vector(source) ++ (target match
      case Citation.Target.Record(uid) => Vector(uid)
      case Citation.Target.Name(_)     => Vector.empty)
    def localized(mapped: Map[Id[Record], Id[Record]]): Citation =
      val next = target match
        case Citation.Target.Record(uid) => Citation.Target.Record(mapped.getOrElse(uid, uid))
        case Citation.Target.Name(value) => Citation.Target.Name(value)
      Citation(mapped.getOrElse(source, source), next, kind)

  object Citation:
    import util.identity.Record as Identity

    enum Target derives CanEqual:
      case Record(uid: Id[Identity])
      case Name(value: Edge.Name)
    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]

    def listed: Ordering[Citation] = Ordering.fromLessThan { (one, other) =>
      if one.source != other.source then one.source.precedes(other.source)
      else if one.target != other.target then
        (one.target, other.target) match
          case (Target.Record(left), Target.Record(right)) => left.precedes(right)
          case (Target.Name(left), Target.Name(right))     =>
            PlanRelabels.Label.codepoint
              .lt(PlanRelabels.Label.lift.carried(left), PlanRelabels.Label.lift.carried(right))
          case (Target.Record(_), Target.Name(_)) => true
          case (Target.Name(_), Target.Record(_)) => false
      else
        PlanRelabels.Label.codepoint
          .lt(PlanRelabels.Label.lift.carried(one.kind), PlanRelabels.Label.lift.carried(other.kind))
    }

  final case class Sides[A](right: Vector[A], left: Vector[A])
  final case class Found(value: Finding, line: BundlePlan.Line)
  final case class Alias(former: Citekey, foreign: Id[Record], uid: Id[Record], created: Bundle.Time)
  private enum Ownership derives CanEqual:
    case Current, Former
  trait Encoding:
    def citation(value: Citation): Either[Problems, PlanMerge.Entry]
    def source(value: Source, template: Source.Matcher.Candidate): Either[Problems, Source.Matcher.Candidate]
    def source(line: BundlePlan.Line, template: Source.Matcher.Candidate): Either[Problems, Source.Matcher.Candidate]
    def finding(value: Finding, template: Found, source: Option[Id[Record]]): Either[Problems, Found]
    def finding(line: BundlePlan.Line, template: Found): Either[Problems, Found]
    def alias(value: Alias): Either[Problems, PlanMerge.Entry]
    def removed(alias: Alias, at: Bundle.Time): PlanQuestions.Text
    def related(
        entry: PlanMerge.Entry,
        mapped: Map[Id[Record], Id[Record]]
    ): Either[Problems, PlanMerge.Entry]
    def folded(
        value: Source,
        left: Source.Matcher.Candidate,
        right: Source.Matcher.Candidate,
        body: Encoding.Body
    ): Either[Problems, Source.Matcher.Candidate]

  object Encoding:
    enum Body derives CanEqual:
      case Left, Right

  enum Refused extends Problem derives CanEqual:
    case Mapping(issue: PlanQuestions.Id)
    case Citekey(issue: PlanQuestions.Id)
    case Taken(issue: PlanQuestions.Id)
    case Finding(uid: Id[Record])
    def outcome: Outcome = Outcome.Conflict

  private object Text extends Newtype[String, Pure]:
    def selfLoop(kind: Citation.Kind): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(s"edge ${unwrap(lift.carried(kind))} from a source to itself (both ends merged into one) — left out")
    )
    def stranded(value: Citation, target: Id[Record], citing: Option[Citekey]): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(
        carry(
          s"edge ${unwrap(lift.carried(value.kind))} from ${citing.fold(value.source.toString)(key => s"$key")} " +
            s"to record ${target.toString} is left out, as that source is neither here nor in the bundle"
        )
      )
    def cautious(left: Finding.Id, right: Finding.Id): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        s"finding ${unwrap(lift.carried(left))}: the same claim as the bundle's ${unwrap(lift.carried(right))} at another confidence — the more cautious is kept"
      )
    )
    def renumbered(from: Finding.Id, to: Finding.Id): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        s"finding ${unwrap(lift.carried(from))}: that id is another finding's here — the bundle's arrives as ${unwrap(lift.carried(to))}"
      )
    )
    def keptName(
        raw: Source.Matcher.Candidate,
        current: Source.Matcher.Candidate,
        owner: Source.Matcher.Candidate
    ): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(
        carry(
          s"source ${raw.value.citekey}: merged into ${current.value.citekey}, its citekey stays with ${owner.value.citekey} here (not kept as an old citekey)"
        )
      )
    private def range(value: Period): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(carry(s"${value.start}..${value.end}"))

    def findingFields(left: Finding, right: Finding): Vector[PlanQuestions.Field] = Vector(
      PlanQuestions.Field(
        PlanQuestions.Text("claim"),
        left = Some(PlanQuestions.Text.lift.carried(left.claim)),
        right = Some(PlanQuestions.Text.lift.carried(right.claim))
      ),
      PlanQuestions.Field(PlanQuestions.Text("period"), left = left.period.map(range), right = right.period.map(range)),
      PlanQuestions.Field(
        PlanQuestions.Text("region"),
        left = left.region.map(PlanQuestions.Text.lift.carried(_)),
        right = right.region.map(PlanQuestions.Text.lift.carried(_))
      ),
      PlanQuestions.Field(
        PlanQuestions.Text("confidence"),
        left =
          left.confidence.map(value => PlanQuestions.Text.lift.carried(carry(value.toString.toLowerCase(Locale.ROOT)))),
        right =
          right.confidence.map(value => PlanQuestions.Text.lift.carried(carry(value.toString.toLowerCase(Locale.ROOT))))
      )
    )
    def description(value: Source): Vector[PlanQuestions.Text] =
      val who = value.authors.take(2).map(raw(_)).mkString("; ") + (if value.authors.size > 2 then " et al." else "")
      Vector(
        PlanQuestions.Text.lift.carried(carry("\"" + raw(value.title) + "\"")),
        PlanQuestions.Text.lift.carried(
          carry(
            (Vector(Option.when(who.nonEmpty)(who)) ++
              Vector(
                value.year.map(_.toString),
                Some(value.doi.fold("no DOI")(value => "DOI " + raw(value))),
                Some(value.status.toString.toLowerCase(Locale.ROOT))
              )).flatten.mkString(" · ")
          )
        )
      )

    def aliasConflict(
        alias: Alias,
        offered: Option[Source.Matcher.Candidate],
        left: Source.Matcher.Candidate,
        ownership: Ownership
    ): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        s"old citekey ${alias.former} names ${offered.fold(alias.foreign.toString)(value => raw(value.value.citekey))} in the bundle, but ${left.value.citekey} here" +
          (if ownership == Ownership.Current then " (its citekey)" else "")
      )
    )
    def near(value: Finding.Similarity): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(
        carry(
          s"near-duplicate findings (claim words alike, Jaccard ${raw(Fingerprint.Similarity.fixed(Fingerprint.Similarity.lift.carried(value)))})"
        )
      )
    private def raw[T, C](value: T)(using Newtype.Lift[T, String, C]): String = unwrap(lift.carried(value))
    def authors(values: Vector[Source.Author]): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(carry(values.map(raw(_)).mkString("; ")))
    def here(value: Source.Title): PlanQuestions.Text = PlanQuestions.Text.lift.carried(carry("here: " + raw(value)))
    def bundle(value: Source.Title): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(carry("bundle: " + raw(value)))
    def hereAuthors(values: Vector[Source.Author]): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(carry("here: " + raw(authors(values))))
    def bundleAuthors(values: Vector[Source.Author]): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(carry("bundle: " + raw(authors(values))))
    def doi(left: Option[Source.Doi], right: Option[Source.Doi]): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(s"DOI differs: ${left.fold("")(raw(_))} here, ${right.fold("")(raw(_))} in the bundle")
    )
    def year(left: Source, right: Source): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(s"year differs: ${left.year.fold("")(_.toString)} here, ${right.year.fold("")(_.toString)} in the bundle")
    )
    def status(left: Source.Status, right: Source.Status): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        s"status differs: ${left.toString.toLowerCase(Locale.ROOT)} here, ${right.toString.toLowerCase(Locale.ROOT)} in the bundle"
      )
    )
    def period(left: Source, right: Source): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(s"period differs: ${left.period.fold("")(value => s"${value.start}..${value.end}")} here, ${right.period
          .fold("")(value => s"${value.start}..${value.end}")} in the bundle")
    )
    def wrongDoi(value: Source.Key): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(carry(s"matched by ${raw(key(value))}: one record has the wrong DOI"))
    private def key(value: Source.Key): T = carry(value match
      case Source.Key.Doi      => "DOI"
      case Source.Key.Original => "original file sha256"
      case Source.Key.Isbn     => "ISBN")
    def strong(value: Source.Key): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(carry(raw(key(value)) + " equal (strong key)"))
    def part(value: Source.Matcher.Part): PlanQuestions.Text =
      val description = value.reason match
        case Source.Matcher.Reason.TitleSame            => "title the same"
        case Source.Matcher.Reason.MainTitleSame        => "main title the same, the subtitle differs"
        case Source.Matcher.Reason.TitlesSimilar(value) =>
          s"titles similar (Jaro-Winkler ${raw(Fingerprint.Similarity.fixed(value))})"
        case Source.Matcher.Reason.TitleWordsOverlap(value) =>
          s"title words overlap (Jaccard ${raw(Fingerprint.Similarity.fixed(value))})"
        case Source.Matcher.Reason.TitlesDiffer              => "titles differ"
        case Source.Matcher.Reason.AuthorsSame               => "authors the same"
        case Source.Matcher.Reason.FirstAuthorSame           => "first author the same"
        case Source.Matcher.Reason.AuthorsOverlap            => "authors overlap"
        case Source.Matcher.Reason.NoAuthorInCommon          => "no author in common"
        case Source.Matcher.Reason.YearSame                  => "year the same"
        case Source.Matcher.Reason.YearsOneApart             => "years one apart"
        case Source.Matcher.Reason.YearsReprint(right, left) => s"years $right and $left, a reprint or edition"
        case Source.Matcher.Reason.YearsApart(right, left)   => s"years $right and $left"
        case Source.Matcher.Reason.VenueSame                 => "venue the same"
        case Source.Matcher.Reason.VenuesDiffer              => "venues differ"
        case Source.Matcher.Reason.BodySame                  => "the same OCR body"
        case Source.Matcher.Reason.BodiesAlike(value)        =>
          s"OCR bodies alike (MinHash ${raw(Fingerprint.Similarity.fixed(value))})"
        case Source.Matcher.Reason.BodiesPartlyAlike(value) =>
          s"OCR bodies partly alike (MinHash ${raw(Fingerprint.Similarity.fixed(value))})"
        case Source.Matcher.Reason.BodiesDiffer(value) =>
          s"OCR bodies differ (MinHash ${raw(Fingerprint.Similarity.fixed(value))})"
        case Source.Matcher.Reason.OldCitekey(label) => s"'$label' is an old citekey of the other"
      PlanQuestions.Text.lift.carried(carry(description + " (" + raw(MatchWeights.Weight.signed(value.weight)) + ")"))
    def alternative(value: Source.Matcher.Alternative): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(
        carry(
          s"also resembles ${value.candidate.value.citekey} (score ${raw(MatchWeights.Weight.signed(value.score))})"
        )
      )
    def basis(value: Source.Matcher.Compared): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(carry(if value.strong.nonEmpty then
        value.strong.map(key).map(raw(_)).mkString(", ")
      else "score " + raw(MatchWeights.Weight.signed(value.score))))
    def sameWork(value: Source.Matcher.Pair): PlanQuestions.Text =
      val flags = value.flags.toVector.sortBy(_.ordinal).map {
        case Source.Matcher.Concern.Doi =>
          s"two different DOIs: ${value.left.value.doi.fold("")(raw(_))} here, ${value.right.value.doi.fold("")(raw(_))} in the bundle"
        case Source.Matcher.Concern.Year =>
          s"years ${value.left.value.year.fold("0")(_.toString)} here and ${value.right.value.year.fold("0")(_.toString)} in the bundle: another edition?"
        case Source.Matcher.Concern.Title => "titles differ"
      }
      val score = raw(MatchWeights.Weight.signed(value.compared.score))
      PlanQuestions.Text.lift.carried(carry(if flags.nonEmpty then
        s"the same work? ${flags.mkString("; ")} (score $score)"
      else s"possibly the same work (score $score)"))
    def body(value: Option[Fingerprint.Similarity]): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(
        carry("OCR bodies differ" + value.fold("")(value => s" (MinHash ${raw(Fingerprint.Similarity.fixed(value))})"))
      )
    def alias(value: Citekey): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(carry(s"citekey $value is an old citekey (alias) of another source here"))
    def collision(value: Source.Matcher.Compared): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(
        carry(s"same citekey, different works (score ${raw(MatchWeights.Weight.signed(value.score))})")
      )
    def fields(left: Source.Matcher.Candidate, right: Source.Matcher.Candidate): Vector[PlanQuestions.Field] =
      val l = left.value
      val r = right.value
      def written(value: String): PlanQuestions.Text = PlanQuestions.Text.lift.carried(carry(value))
      def list[T, C](values: Vector[T])(using Newtype.Lift[T, String, C]): Option[PlanQuestions.Text] =
        Option.when(values.nonEmpty)(written(values.map(raw(_)).mkString("; ")))
      def prose[T, C](value: Option[T])(using Newtype.Lift[T, String, C]): Option[PlanQuestions.Text] =
        value
          .map(Fingerprint.Text.lift.carried(_))
          .flatMap(Fingerprint.Text.present)
          .map(PlanQuestions.Text.lift.carried(_))
      Vector(
        PlanQuestions.Field(
          PlanQuestions.Text("citekey"),
          left = Some(PlanQuestions.Text.lift.carried(l.citekey)),
          right = Some(PlanQuestions.Text.lift.carried(r.citekey))
        ),
        PlanQuestions.Field(
          PlanQuestions.Text("title"),
          left = Some(PlanQuestions.Text.lift.carried(l.title)),
          right = Some(PlanQuestions.Text.lift.carried(r.title))
        ),
        PlanQuestions.Field(PlanQuestions.Text("authors"), left = list(l.authors), right = list(r.authors)),
        PlanQuestions.Field(
          PlanQuestions.Text("year"),
          left = l.year.map(value => written(value.toString)),
          right = r.year.map(value => written(value.toString))
        ),
        PlanQuestions.Field(
          PlanQuestions.Text("DOI"),
          left = l.doi.map(PlanQuestions.Text.lift.carried(_)),
          right = r.doi.map(PlanQuestions.Text.lift.carried(_))
        ),
        PlanQuestions.Field(
          PlanQuestions.Text("venue"),
          left = l.venue.map(PlanQuestions.Text.lift.carried(_)),
          right = r.venue.map(PlanQuestions.Text.lift.carried(_))
        ),
        PlanQuestions.Field(
          PlanQuestions.Text("status"),
          left = Some(written(l.status.toString.toLowerCase(Locale.ROOT))),
          right = Some(written(r.status.toString.toLowerCase(Locale.ROOT)))
        ),
        PlanQuestions.Field(
          PlanQuestions.Text("period"),
          left = l.period.map(value => written(s"${value.start}..${value.end}")),
          right = r.period.map(value => written(s"${value.start}..${value.end}"))
        ),
        PlanQuestions.Field(PlanQuestions.Text("tags"), left = list(l.tags), right = list(r.tags)),
        PlanQuestions.Field(PlanQuestions.Text("summary"), left = prose(l.summary), right = prose(r.summary)),
        PlanQuestions.Field(PlanQuestions.Text("notes"), left = prose(l.notes), right = prose(r.notes)),
        PlanQuestions.Field(
          PlanQuestions.Text("OCR body"),
          left = left.body.map(value => written("sha256 " + raw(value).take(12) + "…")),
          right = right.body.map(value => written("sha256 " + raw(value).take(12) + "…"))
        )
      )
