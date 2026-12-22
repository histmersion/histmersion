package com.histmersion
package domain.automation.agents

import domain.automation.models.ModelRef
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final class RunRead(runs: RunService, journal: StepJournal):
  def listed(
      query: RunRead.Query,
      settings: RunRead.Settings,
      registered: Set[RunJobs.Pipeline]
  ): Either[Problems, RunRead.Page] =
    for
      records <- runs.listed
      _ <- query.pipelines
        .find(pipeline => !registered.contains(pipeline) && !records.exists(_.row.pipeline == pipeline))
        .fold[Either[Problems, Unit]](Right(()))(pipeline =>
          Left(NonEmptyVector.one(RunRead.Refused.UnknownPipeline(pipeline)))
        )
      before <- anchor(records, query.before)
      through <- anchor(records, query.upTo)
      summaries <- journal.summaries(records.map(_.row.id))
    yield
      val entries = records.map(record => RunRead.Entry(record, summaries.getOrElse(record.row.id, StepSummary.empty)))
      val matching = entries.filter(query.matches(_))
      val window = matching.filter(entry =>
        before.forall(anchor => RunRead.older(record = entry.record, anchor = anchor)) && through.forall(anchor =>
          !RunRead.older(record = entry.record, anchor = anchor)
        )
      )
      val selected = settings.size(query.limit).first(window)
      val next = selected.lastOption
        .filter(last => matching.exists(entry => RunRead.older(record = entry.record, anchor = last.record)))
        .map(_.record.row.id)
      val states = entries
        .filter(query.modify(_.states).setTo(Set.empty).matches(_))
        .groupMapReduce(_.record.state)(_ => RunRead.Count.one)(RunRead.Count.added)
        .iterator
        .map(pair => RunRead.StateCount(pair._1, pair._2))
        .toVector
        .sortBy(_.state.wire)
      val facets = RunRead.Dimension.values.toVector.map(dimension =>
        val groups = entries
          .filter(query.without(dimension).matches(_))
          .flatMap(entry => dimension.values(entry).map(_ -> entry.record.row.id))
          .groupMapReduce(_._1)(_ => RunRead.Count.one)(RunRead.Count.added)
          .iterator
          .map(pair => RunRead.ValueCount(pair._1, pair._2))
          .toVector
          .sortWith((a, b) =>
            if a.count == b.count then Ordering[RunRead.Value].lt(a.value, b.value)
            else Ordering[RunRead.Count].gt(a.count, b.count)
          )
        RunRead.Facet(dimension, settings.facets.first(groups))
      )
      RunRead.Page(selected, RunRead.Count.of(matching), next, states, facets)

  private def anchor(
      records: Vector[RunService.Record],
      id: Option[Id[RunJobs.Row]]
  ): Either[Problems, Option[RunService.Record]] = id match
    case None     => Right(None)
    case Some(id) =>
      records.find(_.row.id == id).map(Some(_)).toRight(NonEmptyVector.one(RunRead.Refused.MissingCursor(id)))

object RunRead:
  final case class Settings(page: Paging.Size, most: Paging.Size, facets: Paging.Size):
    def size(asked: Option[Paging.Asked]): Paging.Size = Ordering[Paging.Size].min(Paging.Asked.size(asked, page), most)

  final case class Query(
      states: Set[RunState],
      pipelines: Set[RunJobs.Pipeline],
      managers: Set[RunJobs.Manager],
      goal: Option[RunJobs.Goal],
      models: Set[ModelRef.Wire],
      providers: Set[ModelRef.Provider],
      origins: Set[RunJobs.Origin],
      since: Option[RunJobs.Stamp],
      until: Option[RunJobs.Stamp],
      subject: Option[Subject],
      limit: Option[Paging.Asked],
      before: Option[Id[RunJobs.Row]],
      upTo: Option[Id[RunJobs.Row]]
  ) derives CanEqual:
    private[agents] def matches(entry: Entry): Boolean =
      val row = entry.record.row
      (states.isEmpty || states.contains(entry.record.state)) &&
      (pipelines.isEmpty || pipelines.contains(row.pipeline)) &&
      (managers.isEmpty || row.specification.manager.exists(managers.contains)) &&
      goal.forall(value => row.specification.goal.contains(value)) &&
      (models.isEmpty || entry.models.exists(models.contains)) &&
      (providers.isEmpty || entry.models.map(ModelRef.Wire.provider).exists(providers.contains)) &&
      (origins.isEmpty || origins.contains(row.specification.origin.getOrElse(RunJobs.Origin("person")))) &&
      since.forall(value => Ordering[RunJobs.Stamp].gteq(row.created, value)) &&
      until.forall(value => Ordering[RunJobs.Stamp].lt(row.created, value)) &&
      subject.forall(Subject.matches(_, row.target))

    private[agents] def without(dimension: Dimension): Query = dimension match
      case Dimension.Pipeline => this.modify(_.pipelines).setTo(Set.empty)
      case Dimension.Manager  => this.modify(_.managers).setTo(Set.empty)
      case Dimension.Model    => this.modify(_.models).setTo(Set.empty)
      case Dimension.Provider => this.modify(_.providers).setTo(Set.empty)
      case Dimension.Origin   => this.modify(_.origins).setTo(Set.empty)

  final case class Entry(record: RunService.Record, summary: StepSummary):
    def models: Set[ModelRef.Wire] = summary.models ++ record.row.specification.model.map(ModelRef.Wire.lift.carried(_))

  final case class Page(
      entries: Vector[Entry],
      total: Count,
      next: Option[Id[RunJobs.Row]],
      states: Vector[StateCount],
      facets: Vector[Facet]
  )
  final case class StateCount(state: RunState, count: Count)
  final case class Facet(dimension: Dimension, values: Vector[ValueCount])
  final case class ValueCount(value: Value, count: Count)

  enum Dimension derives CanEqual:
    case Pipeline, Origin, Manager, Model, Provider

    private[agents] def values(entry: Entry): Set[Value] = this match
      case Pipeline => Set(Value.lift.carried(entry.record.row.pipeline))
      case Origin  => Set(Value.lift.carried(entry.record.row.specification.origin.getOrElse(RunJobs.Origin("person"))))
      case Manager => entry.record.row.specification.manager.map(Value.lift.carried(_)).toSet
      case Model   => entry.models.map(Value.lift.carried(_))
      case Provider => entry.models.map(ModelRef.Wire.provider).map(Value.lift.carried(_))

  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]:
    private[agents] def matches(subject: Subject, target: RunJobs.Target): Boolean =
      unwrap(lift.carried(target)).toLowerCase(Locale.ROOT).contains(unwrap(subject).toLowerCase(Locale.ROOT))

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[agents] def one: Count = Count(1)
    private[agents] def added(left: Count, right: Count): Count = carry(unwrap(left) + unwrap(right))
    private[agents] def of(values: Iterable[?]^): Count = carry(values.size)

  type Value = Value.T
  object Value extends Newtype[String, Pure]

  enum Refused extends Problem derives CanEqual:
    case MissingCursor(id: Id[RunJobs.Row])
    case UnknownPipeline(pipeline: RunJobs.Pipeline)
    def outcome: Outcome = this match
      case MissingCursor(_)   => Outcome.NotFound
      case UnknownPipeline(_) => Outcome.Usage

  private def older(record: RunService.Record, anchor: RunService.Record): Boolean =
    val time = Ordering[RunJobs.Stamp].compare(record.row.created, anchor.row.created)
    time < 0 || (time == 0 && record.row.id.precedes(anchor.row.id))
