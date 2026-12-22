package com.histmersion
package domain.automation.stored

import domain.automation.subjects.{Approval, Goal, OpenWork, Proposal, Subject}
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

object AdditionalProposal:
  final case class Selection(
      query: Option[OpenWork.Text],
      topics: Vector[OpenWork.Text],
      tags: Vector[OpenWork.Text],
      status: Vector[OpenWork.Text],
      places: Vector[OpenWork.Text],
      authors: Vector[OpenWork.Text],
      from: Option[OpenWork.Number],
      to: Option[OpenWork.Number],
      extraQueries: Vector[OpenWork.Text]
  ) derives KindlingsJsonValueCodec:
    def domain: Proposal.Selection = Proposal.Selection(
      query = query,
      topics = topics,
      tags = tags,
      status = status,
      places = places,
      authors = authors,
      from = from,
      to = to,
      extraQueries = extraQueries
    )
  final case class Filtered(
      slug: Subject,
      filter: Selection,
      rationale: OpenWork.Text,
      total: OpenWork.Number,
      cited: OpenWork.Number,
      citedIn: OpenWork.Number,
      missed: Vector[Subject],
      sample: Vector[Subject]
  ) derives KindlingsJsonValueCodec:
    def domain: Proposal.Filtered = Proposal.Filtered(
      slug = slug,
      filter = filter.domain,
      rationale = rationale,
      total = total,
      cited = cited,
      citedIn = citedIn,
      missed = missed,
      sample = sample
    )
  final case class Article(
      slug: Subject,
      title: OpenWork.Text,
      kind: OpenWork.Text,
      filter: Selection,
      why: OpenWork.Text,
      hits: OpenWork.Number,
      overlap: Proposal.Ratio,
      overlapWith: Option[Subject]
  ) derives KindlingsJsonValueCodec:
    def domain: Proposal.Article = Proposal.Article(
      slug = slug,
      title = title,
      kind = kind,
      filter = filter.domain,
      why = why,
      hits = hits,
      overlap = overlap,
      overlapWith = overlapWith
    )
  final case class Planned(
      goal: Subject,
      rationale: OpenWork.Text,
      articles: Vector[Article],
      dropped: Vector[WorkProposal.Issue]
  ) derives KindlingsJsonValueCodec:
    def domain: Proposal.Planned = Proposal.Planned(goal, rationale, articles.map(_.domain), dropped.map(_.domain))
  final case class Reason(citekey: Subject, reason: OpenWork.Text) derives KindlingsJsonValueCodec:
    def domain: Proposal.Reason = Proposal.Reason(citekey, reason)
  final case class Draft(
      slug: Subject,
      mode: OpenWork.Text,
      title: OpenWork.Text,
      kind: OpenWork.Text,
      text: OpenWork.Text,
      summary: Option[OpenWork.Text],
      section: Option[OpenWork.Text],
      cited: Vector[Subject],
      notUsed: Vector[Subject],
      problems: Vector[OpenWork.Text],
      filter: OpenWork.Text,
      reasons: Vector[Reason]
  ) derives KindlingsJsonValueCodec:
    def domain: Proposal.Draft = Proposal.Draft(
      slug = slug,
      mode = mode,
      title = title,
      kind = kind,
      text = text,
      summary = summary,
      section = section,
      cited = cited,
      notUsed = notUsed,
      problems = problems,
      filter = filter,
      reasons = reasons.map(_.domain)
    )
  final case class Hinted(
      managerId: Subject,
      hint: OpenWork.ApprovalId,
      text: OpenWork.Text,
      effect: Effect,
      by: OpenWork.Text,
      why: OpenWork.Text
  ) derives KindlingsJsonValueCodec:
    def domain: Proposal.Hinted =
      Proposal.Hinted(managerId = managerId, hint = hint, text = text, effect = effect.domain, by = by, why = why)
  final case class Effect(
      action: OpenWork.Text,
      targets: Vector[Subject],
      tag: Option[OpenWork.Text],
      topic: Option[OpenWork.Text],
      goal: Option[Goal.Slug],
      until: Option[OpenWork.Text],
      untilSource: Option[Subject],
      priority: Option[OpenWork.Number],
      config: Option[Configuration]
  ) derives KindlingsJsonValueCodec:
    def domain: Proposal.Effect = Proposal.Effect(
      action = action,
      targets = targets,
      tag = tag,
      topic = topic,
      goal = goal,
      until = until,
      untilSource = untilSource,
      priority = priority,
      config = config.map(_.domain)
    )
  final case class Model(role: OpenWork.Text, model: OpenWork.Text) derives KindlingsJsonValueCodec:
    def domain: Proposal.Model = Proposal.Model(role = role, model = model)
  final case class Configuration(
      maxRuns: Option[OpenWork.Number],
      maxOpen: Option[OpenWork.Number],
      rounds: Option[OpenWork.Number],
      maxRunsPerArticle: Option[OpenWork.Number],
      noProgressRuns: Option[OpenWork.Number],
      reopenLimit: Option[OpenWork.Number],
      cooldownMinutes: Option[OpenWork.Number],
      lowWater: Option[OpenWork.Number],
      refillBatch: Option[OpenWork.Number],
      maxFailures: Option[OpenWork.Number],
      budgetUsd: Option[Proposal.Ratio],
      includeTags: Option[Vector[OpenWork.Text]],
      includeGoal: Option[Goal.Slug],
      models: Option[Vector[Model]],
      staleAfterDays: Option[OpenWork.Number],
      inferFilter: Option[OpenWork.Flag],
      minSources: Option[OpenWork.Number],
      maxArticles: Option[OpenWork.Number],
      sweeps: Option[Vector[OpenWork.Text]],
      autoIngest: Option[OpenWork.Flag],
      autoIngestPerDay: Option[OpenWork.Number],
      dailyUsd: Option[Proposal.Ratio],
      autoApprove: Option[OpenWork.Flag],
      extendMinNew: Option[OpenWork.Number]
  ) derives KindlingsJsonValueCodec:
    def domain: Proposal.Configuration = Proposal.Configuration(
      maxRuns = maxRuns,
      maxOpen = maxOpen,
      rounds = rounds,
      maxRunsPerArticle = maxRunsPerArticle,
      noProgressRuns = noProgressRuns,
      reopenLimit = reopenLimit,
      cooldownMinutes = cooldownMinutes,
      lowWater = lowWater,
      refillBatch = refillBatch,
      maxFailures = maxFailures,
      budgetUsd = budgetUsd,
      includeTags = includeTags,
      includeGoal = includeGoal,
      models = models.map(_.map(_.domain)),
      staleAfterDays = staleAfterDays,
      inferFilter = inferFilter,
      minSources = minSources,
      maxArticles = maxArticles,
      sweeps = sweeps,
      autoIngest = autoIngest,
      autoIngestPerDay = autoIngestPerDay,
      dailyUsd = dailyUsd,
      autoApprove = autoApprove,
      extendMinNew = extendMinNew
    )

  private given Transformer[OpenWork.Issue, WorkProposal.Issue] = issue =>
    issue
      .into[WorkProposal.Issue]
      .withFieldRenamed(_.kind, _.`case`)
      .withFieldComputed(
        _.data,
        written =>
          Option.when(written.actor == OpenWork.Actor.Agents)(Json.obj("cause" -> Json.fromString("plan-quota")))
      )
      .transform

  def written(value: Proposal): String = value match
    case Proposal.Filter(filtered)  => writeToString(filtered.transformInto[Filtered])
    case Proposal.Articles(planned) => writeToString(planned.transformInto[Planned])
    case Proposal.Published(draft)  => writeToString(draft.transformInto[Draft])
    case Proposal.Hint(hinted)      => writeToString(hinted.transformInto[Hinted])

  private def decoded[A](document: String)(using codec: KindlingsJsonValueCodec[A]): Option[A] =
    try Some(readFromString[A](document)(using codec))
    catch case _: JsonReaderException => None

  def read(kind: Approval.Kind, document: String): Option[Proposal] =
    if kind == Approval.Kind("article-filter") then decoded[Filtered](document).map(p => Proposal.Filter(p.domain))
    else if kind == Approval.Kind("article-plan") then decoded[Planned](document).map(p => Proposal.Articles(p.domain))
    else if kind == Approval.Kind("article-publish") then
      decoded[Draft](document).map(p => Proposal.Published(p.domain))
    else if kind == Approval.Kind("hint-effect") then decoded[Hinted](document).map(p => Proposal.Hint(p.domain))
    else None
