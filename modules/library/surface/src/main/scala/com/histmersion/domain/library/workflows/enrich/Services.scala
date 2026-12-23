package com.histmersion
package domain.library.workflows.enrich

import domain.automation.agents.{Checkpoint, RunService, RunSteps}
import domain.automation.approvals.{ApprovalService, DecisionPolicy, DecisionState}
import domain.automation.subjects.{AgentRun, Approval, Goal, OpenWork, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.catalogue.places.{FindingPlacements, FindingPlaces, Place}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.LibraryControllers
import domain.library.acquisition.{
  Assessment,
  Deposited,
  Discovery,
  DiscoveryControllers,
  Work,
  Worklist,
  WorklistService
}
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.library.sources.{Body, Patch, Source, SourceService}
import domain.library.workflows.{Enrichment, EnrichmentCheck, EnrichSource}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import operations.registry.Answers
import util.database.Savepoints
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock
import java.util.Locale

final class Services(
    sources: SourceService,
    placements: FindingPlacements,
    geography: Geography,
    publication: Assessment.Publication,
    approvals: ApprovalService,
    proposals: ApprovalService.Proposals,
    settlement: ApprovalService.Effects,
    policy: Live[DecisionPolicy],
    worklist: WorklistService,
    queues: QueueService,
    authorizer: Authorizer,
    answers: Answers,
    settings: Live[EnrichSource.Settings],
    savepoints: Savepoints,
    clock: Clock
) extends EnrichSource.Owner:
  import Services.*

  def load(record: RunService.Record): Either[Problems, EnrichSource.Loaded] = reading(record) {
    for
      key <- Citekey.lift
        .parsed(record.row.target)
        .left
        .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))
      source <- sources.get(key)
      scan <- sources.scan(source.citekey)
      text <- scan
        .map(_.trimmed)
        .flatMap(_.converted)
        .toRight(NonEmptyVector.one(EnrichSource.Refused.NoText(source.citekey)))
      findings <- sources.findings(source.citekey)
      config = settings.current
    yield EnrichSource.Loaded(
      source.citekey,
      source.title,
      source.authors,
      source.year,
      source.venue,
      source.status,
      hasSummary =
        if source.summary.flatMap(_.present).nonEmpty then EnrichSource.Filled.Yes else EnrichSource.Filled.No,
      hasNotes = if source.notes.flatMap(_.trimmed).nonEmpty then EnrichSource.Filled.Yes else EnrichSource.Filled.No,
      hasPeriod = if source.period.nonEmpty then EnrichSource.Filled.Yes else EnrichSource.Filled.No,
      source.period,
      source.topics,
      source.regions,
      findings.map(_.claim),
      source.updated,
      text.sliced(Body.Offset(0), config.head).text,
      Enrichment.Window.split(text, config.windowChars, config.maxWindows),
      source.tags,
      source.doi.flatMap(doi => Work.Doi.parsed(Work.Written.lift.carried(doi)))
    )
  }

  def metadata(
      record: RunService.Record,
      loaded: EnrichSource.Loaded,
      read: EnrichSource.Read[Work],
      observations: RunSteps.Observations
  ): Either[Problems, EnrichSource.Metadata] =
    val _ = record
    readResult(EnrichmentCheck.Text("metadata"), read, observations)(why =>
      EnrichSource.Metadata(EnrichSource.Ran.No, Vector.empty, Some(why))
    ) { work =>
      val differences = Text.compared(loaded, work)
      warnings(
        differences.map(value => Text.warning(phase = EnrichmentCheck.Text("metadata"), why = value)),
        observations
      )
        .map(_ => EnrichSource.Metadata(EnrichSource.Ran.Yes, differences, None))
    }

  def geocode(
      record: RunService.Record,
      findings: Vector[EnrichmentCheck.Verified],
      observations: RunSteps.Observations
  ): Either[Problems, EnrichSource.Geocoded] =
    findings.foldLeft[Either[Problems, EnrichSource.Geocoded]](
      Right(EnrichSource.Geocoded(Vector.empty, Vector.empty))
    ) { (before, finding) =>
      for
        placed <- before
        hit <- finding.place.fold[Either[Problems, Option[Geography.Hit]]](Right(None))(name =>
          geography.found(record, name, finding.placeKind, finding.period)
        )
        _ <- finding.place.fold[Either[Problems, Unit]](Right(())) { name =>
          hit match
            case None        => observations.warning(Text.unknownPlace(name))
            case Some(found) =>
              warnings(
                found.resolution.approximate.toVector.map(approximation => Text.approximate(approximation.describe)),
                observations
              )
        }
        input = Finding.Input(
          finding.claim,
          finding.place,
          hit.flatMap(_.point),
          finding.period,
          finding.periodName,
          finding.tags,
          Some(finding.confidence),
          None
        )
        choice = finding.place.map(name =>
          EnrichSource.Choice(
            finding.claim,
            name,
            hit.map(_.resolution.placeId),
            hit.map(_.resolution.label),
            hit
              .filter(_.resolution.approximate.nonEmpty)
              .map(found => Text.approximations(found.resolution.approximate.toVector.map(_.describe)))
          )
        )
      yield EnrichSource.Geocoded(placed.findings :+ input, placed.choices ++ choice)
    }

  def patch(
      record: RunService.Record,
      loaded: EnrichSource.Loaded,
      classified: EnrichmentCheck.Classified,
      geocoded: EnrichSource.Geocoded,
      notes: Source.Notes,
      writes: RunSteps.Writes
  )(using creator: Creator): Either[Problems, EnrichSource.Patched] = writing(record) {
    val plan = Enrichment.Patch.of(loaded, classified, geocoded.findings, notes)
    writes.write(Documents.patch(plan.patch)) {
      savepoints.attempt(sources.patch(loaded.citekey, plan.patch, creator)).flatMap {
        case Right(written) => placed(written).map(_ => plan.checkpoint)
        case Left(problems) if problems.toVector.forall {
              case Patch.Problem.Stale(_, _) => true
              case _                         => false
            } =>
          for
            fresh <- load(record)
            known = fresh.existingClaims
              .map(claim => Enrichment.Quote.normalized(Enrichment.Quote.lift.carried(claim)))
              .toSet
            pending = geocoded.findings.filterNot(finding =>
              known.contains(Enrichment.Quote.normalized(Enrichment.Quote.lift.carried(finding.claim)))
            )
            rebuilt = Enrichment.Patch.of(fresh, classified, pending, notes)
            written <- sources.patch(fresh.citekey, rebuilt.patch, creator)
            _ <- placed(written)
          yield rebuilt.checkpoint
        case Left(problems) => Left(problems)
      }
    }(plan.checkpoint)
  }

  private def placed(source: Source)(using Granted.LibraryWrite): Either[Problems, Unit] =
    for
      findings <- sources.findings(source.citekey)
      _ <- placements.replaced(
        FindingPlaces.Source(
          source.uid,
          FindingPlaces.Source.Key.lift.carried(source.citekey),
          findings.map(finding =>
            FindingPlaces.Finding(
              FindingPlaces.Finding.Id.lift.carried(finding.id),
              finding.region.map(Place.Name.Value.lift.carried(_)),
              finding.period.map(span => Place.Period(start = Some(span.start), end = Some(span.end))),
              finding.point.map(point =>
                Place.Point(Place.Lat.lift.carried(point.latitude), Place.Lon.lift.carried(point.longitude))
              )
            )
          )
        )
      )
    yield ()

  def references(
      record: RunService.Record,
      loaded: EnrichSource.Loaded,
      read: EnrichSource.Read[Deposited.Listed],
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using creator: Creator): Either[Problems, EnrichSource.Upstreamed] =
    readResult(EnrichmentCheck.Text("refs"), read, observations)(skipped) { listed =>
      writing(record) {
        for
          source <- sameDoi(loaded)
          holding <- sources.holdingDois(listed.references.flatMap(_.doi).map(Source.Doi.lift.carried(_)).toSet)
          keys <- sources.citekeys
          resolved = Deposited.resolved(
            listed.references,
            holding.map((doi, key) => Work.Doi.lift.carried(doi) -> key),
            keys.toSet
          )
          wired <- sources.edges(source.citekey)
          fresh = resolved
            .flatMap(_.citekey)
            .filterNot(_ == source.citekey)
            .distinct
            .map(key => Edge.Input(Edge.Name.of(key), Edge.Kind.References, None))
            .filterNot(edge => wired.outgoing.contains(Edge.Outgoing(edge.to, edge.kind)))
          doi <- loaded.doi.toRight(NonEmptyVector.one(Discovery.Problem.Changed(loaded.citekey)))
          report = Discovery.Referenced(
            Work.Written.lift.carried(loaded.citekey),
            doi,
            listed.backend,
            resolved,
            Discovery.Added.none
          )
          added <- writes.write(Documents.references(report)) {
            if fresh.isEmpty then Right(Discovery.Added.none)
            else
              sources
                .patch(
                  source.citekey,
                  Patch.empty
                    .modify(_.edges)
                    .setTo(Some(Patch.Edges(add = fresh, remove = Vector.empty)))
                    .modify(_.expected)
                    .setTo(Some(source.updated)),
                  creator
                )
                .map(_ => Discovery.Added.of(fresh))
          }(Discovery.Added.none)
        yield EnrichSource.Upstreamed(EnrichSource.Ran.Yes, Text.references(resolved, added), EnrichSource.Retracted.No)
      }
    }

  def assess(
      record: RunService.Record,
      loaded: EnrichSource.Loaded,
      read: EnrichSource.Read[Assessment],
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using creator: Creator): Either[Problems, EnrichSource.Upstreamed] =
    readResult(EnrichmentCheck.Text("assess"), read, observations)(skipped) { report =>
      writing(record) {
        for
          _ <- sameDoi(loaded)
          settled <- writes.write(Documents.assessed(report))(
            publication.settle(report, Discovery.Mode.Apply, Assessment.Force.Respect, creator)
          )(report)
          retracted = settled.verdict == Assessment.Verdict.Retracted
          _ <- if retracted then observations.warning(Text.retracted(settled)) else Right(())
        yield EnrichSource.Upstreamed(
          EnrichSource.Ran.Yes,
          Text.assessed(settled),
          if retracted then EnrichSource.Retracted.Yes else EnrichSource.Retracted.No
        )
      }
    }

  def status(
      record: RunService.Record,
      loaded: EnrichSource.Loaded,
      classified: EnrichmentCheck.Classified,
      patched: EnrichSource.Patched,
      assessed: EnrichSource.Upstreamed,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, EnrichSource.Routed] =
    if patched.fieldsSet.contains(EnrichmentCheck.Text("status")) then
      Right(
        EnrichSource.Routed(
          applied = Some(Text.status(classified.status)),
          approval = None,
          EnrichmentCheck.Text("filled by the patch")
        )
      )
    else if classified.status == Source.Status.Unassessed then
      Right(EnrichSource.Routed(applied = None, approval = None, EnrichmentCheck.Text("no status proposed")))
    else if assessed.retracted == EnrichSource.Retracted.Yes then
      Right(EnrichSource.Routed(applied = None, approval = None, Text.suppressed(classified.status)))
    else
      val proposal = ApprovalService.SourceProposal(
        Approval.Kind("status-change"),
        Subject.lift.carried(loaded.citekey),
        status = Some(OpenWork.Text.lift.carried(Text.status(classified.status))),
        edgeKind = None,
        target = None,
        evidence = Some(OpenWork.Text.lift.carried(Text.evidence(classified.statusEvidence))),
        quote = None
      )
      statusResult(observations) {
        writes.write(Checkpoint.Output.lift.carried(proposals.source(proposal))) {
          for
            source <- reading(record)(sources.get(loaded.citekey))
            routed <-
              if source.status == classified.status then
                Right(EnrichSource.Routed(applied = None, approval = None, Text.already(source)))
              else
                authorizer
                  .lend(Grant.ResearchWrite, principal(record)) {
                    val permission = policy.current
                      .modify(_.authority)
                      .setTo(if RunJobs.Origin.mode(record.row.specification.origin) == RunJobs.Origin.Mode.Manual then
                        Set(proposal.kind)
                      else Set.empty)
                    approvals
                      .propose(
                        ApprovalService.Proposed(
                          proposal.kind,
                          proposal.citekey,
                          Some(Text.run(record)),
                          None,
                          proposals.source(proposal),
                          ApprovalService.Details(
                            citekey = Some(proposal.citekey),
                            status = proposal.status,
                            current = Some(OpenWork.Text.lift.carried(Text.status(source.status))),
                            edgeKind = None,
                            target = None
                          )
                        ),
                        permission
                      )(settlement)
                      .flatMap { decision =>
                        val note = Text.decided(decision, loaded.citekey, classified.status)
                        decision.state match
                          case DecisionState.Open =>
                            observations
                              .warning(Text.waiting(decision, classified.status))
                              .map(_ =>
                                EnrichSource.Routed(
                                  applied = None,
                                  approval = Some(EnrichmentCheck.Text.lift.carried(Text.id(decision.id))),
                                  note
                                )
                              )
                          case DecisionState.Approved =>
                            Right(
                              EnrichSource.Routed(applied = Some(Text.status(classified.status)), approval = None, note)
                            )
                          case DecisionState.Failed =>
                            observations
                              .warning(RunJobs.Warning.lift.carried(note))
                              .map(_ => EnrichSource.Routed(applied = None, approval = None, note))
                          case DecisionState.Rejected =>
                            Right(EnrichSource.Routed(applied = None, approval = None, note))
                      }
                  }
                  .flatten
          yield routed
        }(EnrichSource.Routed(applied = None, approval = None, Text.dryProposal(loaded.citekey, classified.status)))
      }

  def close(
      record: RunService.Record,
      loaded: EnrichSource.Loaded,
      patched: EnrichSource.Patched,
      routed: EnrichSource.Routed,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, EnrichSource.Closed] = writing(record) {
    for
      lint <-
        if record.row.dry == RunJobs.Dry.Yes then Right(Vector.empty)
        else
          for
            source <- sources.get(loaded.citekey)
            findings <- sources.findings(loaded.citekey)
          yield Text.lint(source, findings)
      _ <- warnings(lint.map(Text.linted), observations)
      acquire <- record.row.specification.acquireItem
        .fold[Either[Problems, Option[EnrichmentCheck.Text]]](Right(None)) { id =>
          val item = Worklist.Id.lift.carried(id)
          writes
            .write(Documents.fulfilled(item, loaded.citekey)) {
              savepoints
                .attempt(for
                  current <- worklist.find(item)
                  _ <- Either.cond(
                    current.status == Worklist.Status.Open,
                    (),
                    NonEmptyVector.one(Worklist.Problem.NotOpen(item))
                  )
                  _ <- worklist.edit(
                    item,
                    Worklist.Edit(
                      Some(Worklist.Status.Done),
                      text = None,
                      topic = None,
                      Some(Text.reason(current.reason, loaded.citekey)),
                      goal = None,
                      Some(Worklist.Job.lift.carried(Text.run(record))),
                      actor = None
                    )
                  )
                yield Text.ticked(item))
                .map(_.fold(problems => Text.notTicked(item, problems, answers), identity))
            }(Text.dryItem(item))
            .map(Some(_))
        }
      _ <- warnings(
        acquire.filter(Text.failedItem).map(value => RunJobs.Warning.lift.carried(value)).toVector,
        observations
      )
      line = Text.closed(record, loaded.citekey, patched.fieldsSet, approval = routed.approval, acquire = acquire)
      _ <- writes.write(Text.document(line))(
        queues
          .addition(
            QueueItem.Addition(
              QueueItem.List.Log,
              QueueItem.Text.lift.carried(line),
              Some(QueueItem.Topic.day(clock)),
              QueueItem.Status.Open,
              reason = None,
              createdAt = None,
              record.row.specification.goal.map(Goal.Slug.lift.carried(_)),
              Some(QueueItem.Job.lift.carried(Text.run(record)))
            )
          )
          .map(_ => ())
      )(())
      _ <- observations.finished(line, None)
    yield EnrichSource.Closed(line, lint, acquire)
  }

  private def statusResult(observations: RunSteps.Observations)(
      work: => Either[Problems, EnrichSource.Routed]
  ): Either[Problems, EnrichSource.Routed] = savepoints.attempt(work).flatMap {
    case Right(result)  => Right(result)
    case Left(problems) =>
      val why = Text.problems(problems, answers)
      observations
        .warning(Text.warning(phase = EnrichmentCheck.Text("status"), why = why))
        .map(_ => EnrichSource.Routed(applied = None, approval = None, why))
  }

  private def sameDoi(loaded: EnrichSource.Loaded): Either[Problems, Source] = sources
    .get(loaded.citekey)
    .flatMap(source =>
      Either.cond(
        source.doi.flatMap(doi => Work.Doi.parsed(Work.Written.lift.carried(doi))) == loaded.doi,
        source,
        NonEmptyVector.one(Discovery.Problem.Changed(loaded.citekey))
      )
    )

  private def skipped(why: EnrichmentCheck.Text): EnrichSource.Upstreamed =
    EnrichSource.Upstreamed(EnrichSource.Ran.No, why, EnrichSource.Retracted.No)

  private def readResult[A, B](
      phase: EnrichmentCheck.Text,
      read: EnrichSource.Read[A],
      observations: RunSteps.Observations
  )(
      skipped: EnrichmentCheck.Text -> B
  )(publish: A -> Either[Problems, B]): Either[Problems, B] = read match
    case EnrichSource.Read.Skipped(why)     => Right(skipped(why))
    case EnrichSource.Read.Failed(problems) =>
      val why = Text.problems(problems, answers)
      observations.warning(Text.warning(phase = phase, why = why)).map(_ => skipped(why))
    case EnrichSource.Read.Found(value) =>
      savepoints.attempt(publish(value)).flatMap {
        case Right(result)  => Right(result)
        case Left(problems) =>
          val why = Text.problems(problems, answers)
          observations.warning(Text.warning(phase = phase, why = why)).map(_ => skipped(why))
      }

  private def warnings(values: Vector[RunJobs.Warning], observations: RunSteps.Observations): Either[Problems, Unit] =
    values.foldLeft[Either[Problems, Unit]](Right(()))((before, warning) =>
      before.flatMap(_ => observations.warning(warning))
    )

  private def reading[A](record: RunService.Record)(
      work: Granted.LibraryRead ?=> Either[Problems, A]
  ): Either[Problems, A] =
    authorizer.lend(Grant.LibraryRead, principal(record))(work).flatten
  private def writing[A](record: RunService.Record)(
      work: Granted.LibraryWrite ?=> Either[Problems, A]
  ): Either[Problems, A] =
    authorizer.lend(Grant.LibraryWrite, principal(record))(work).flatten
  private def principal(record: RunService.Record): Principal = record.row.starter.getOrElse(Principal.Anonymous)

object Services:
  private object Text extends Newtype[String, Pure]:
    private def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    private[Services] def status(value: Source.Status): EnrichmentCheck.Text =
      EnrichmentCheck.Text.lift.carried(carry(value.toString.toLowerCase(Locale.ROOT)))
    private[Services] def problems(value: Problems, answers: Answers): EnrichmentCheck.Text = EnrichmentCheck.Text.lift
      .carried(carry(value.toVector.map(problem => answers.wire(problem).text.shown).mkString("; ")))
    private[Services] def warning(phase: EnrichmentCheck.Text, why: EnrichmentCheck.Text): RunJobs.Warning =
      RunJobs.Warning.lift.carried(carry(if phase == EnrichmentCheck.Text("metadata") then
        s"metadata: not checked — ${raw(why)}"
      else s"${raw(phase)}: ${raw(why)}"))
    private[Services] def unknownPlace(name: Finding.Region): RunJobs.Warning = RunJobs.Warning.lift.carried(
      carry(s"geocode: no gazetteer place named '${raw(name)}' (finding kept without a point)")
    )
    private[Services] def approximate[A, C](value: A)(using Newtype.Lift[A, String, C]): RunJobs.Warning =
      RunJobs.Warning.lift.carried(carry(s"geocode: ${raw(value)}"))
    private[Services] def approximations[A, C](values: Vector[A])(using
        Newtype.Lift[A, String, C]
    ): EnrichmentCheck.Text = EnrichmentCheck.Text.lift.carried(carry(values.map(raw(_)).mkString("; ")))
    private[Services] def references(values: Vector[Deposited.Resolved], added: Discovery.Added): EnrichmentCheck.Text =
      EnrichmentCheck.Text.lift.carried(
        carry(
          s"${values.size.toString} reference(s), ${values.count(_.citekey.nonEmpty).toString} in the corpus, ${added.shown} edge(s) added"
        )
      )
    private[Services] def assessed(value: Assessment): EnrichmentCheck.Text = EnrichmentCheck.Text.lift.carried(
      carry(
        s"verdict ${value.verdict.wire.shown}${value.applied.fold("")(state => s", status set to ${raw(status(state))}")}"
      )
    )
    private[Services] def retracted(value: Assessment): RunJobs.Warning = RunJobs.Warning.lift.carried(
      carry(s"assess: RETRACTED — ${DiscoveryControllers.assessed(value).recommendation.shown}")
    )
    private[Services] def suppressed(value: Source.Status): EnrichmentCheck.Text =
      EnrichmentCheck.Text.lift.carried(carry(s"${raw(status(value))} not proposed: the source is retracted"))
    private[Services] def evidence(value: EnrichmentCheck.Text): EnrichmentCheck.Text =
      if raw(value).trim.nonEmpty then value else EnrichmentCheck.Text("(the model gave no evidence)")
    private[Services] def already(source: Source): EnrichmentCheck.Text = EnrichmentCheck.Text.lift.carried(
      carry(
        s"nothing to do: [[${source.citekey.shown}]] status → ${raw(status(source.status))} (already ${raw(status(source.status))})"
      )
    )
    private[Services] def id(value: Approval.Id): T = carry(value.shown)
    private[Services] def run(record: RunService.Record): AgentRun.Id =
      AgentRun.Id.lift.carried(carry(record.row.id.shown))
    private[Services] def waiting(record: ApprovalService.Record, value: Source.Status): RunJobs.Warning =
      RunJobs.Warning.lift.carried(
        carry(s"status ${raw(status(value))} not applied: approval ${record.id.shown} waits for a person")
      )
    private[Services] def decided(
        record: ApprovalService.Record,
        key: Citekey,
        value: Source.Status
    ): EnrichmentCheck.Text = EnrichmentCheck.Text.lift.carried(carry(record.state match
      case DecisionState.Open =>
        s"approval ${record.id.shown} waits for a person: [[${key.shown}]] status → ${raw(status(value))}"
      case DecisionState.Approved =>
        s"applied: ${record.result.fold(s"[[${key.shown}]] status → ${raw(status(value))}")(_.shown)}"
      case DecisionState.Failed   => s"not applied: ${record.result.fold("the proposal failed")(_.shown)}"
      case DecisionState.Rejected => s"not applied: ${record.result.fold("the proposal was rejected")(_.shown)}"))
    private[Services] def dryProposal(key: Citekey, value: Source.Status): EnrichmentCheck.Text =
      EnrichmentCheck.Text.lift.carried(carry(s"dry run: not written: [[${key.shown}]] status → ${raw(status(value))}"))
    private[Services] def lint(source: Source, findings: Vector[Finding]): Vector[EnrichmentCheck.Text] = Vector(
      Option.when(findings.isEmpty)(EnrichmentCheck.Text("no-findings: the source has no findings")),
      Option.when(source.period.isEmpty)(EnrichmentCheck.Text("no-period: the source has no period")),
      Option.when(source.status == Source.Status.Unassessed)(
        EnrichmentCheck.Text("unassessed-status: the status is still unassessed")
      )
    ).flatten
    private[Services] def linted(value: EnrichmentCheck.Text): RunJobs.Warning =
      RunJobs.Warning.lift.carried(carry(s"lint: ${raw(value)}"))
    private[Services] def reason(before: Option[Worklist.Reason], key: Citekey): Worklist.Reason =
      val tag = s"ingested as [[${key.shown}]]"
      val previous = before.map(raw(_).trim).filter(_.nonEmpty)
      Worklist.Reason.lift.carried(
        carry(previous.fold(tag)(value => if value.contains(tag) then value else s"$value · $tag"))
      )
    private[Services] def ticked(item: Worklist.Id): EnrichmentCheck.Text =
      EnrichmentCheck.Text.lift.carried(carry(s"ticked off acquisition item ${item.shown}"))
    private[Services] def notTicked(item: Worklist.Id, failures: Problems, answers: Answers): EnrichmentCheck.Text =
      EnrichmentCheck.Text.lift.carried(
        carry(s"acquisition item ${item.shown} NOT ticked off: ${raw(problems(failures, answers))}")
      )
    private[Services] def dryItem(item: Worklist.Id): EnrichmentCheck.Text =
      EnrichmentCheck.Text.lift.carried(carry(s"acquisition item ${item.shown} not ticked off (dry run: not written)"))
    private[Services] def failedItem(value: EnrichmentCheck.Text): Boolean = raw(value).contains("NOT")
    private[Services] def closed(
        record: RunService.Record,
        key: Citekey,
        fields: Vector[EnrichmentCheck.Text],
        approval: Option[EnrichmentCheck.Text],
        acquire: Option[EnrichmentCheck.Text]
    ): RunJobs.Progress =
      val changed = if fields.isEmpty then "nothing new" else fields.map(raw(_)).mkString(", ")
      val waiting = approval.fold("")(id => s"; its status proposal waits for approval ${raw(id)}")
      val item = acquire.fold("")(value => s"; ${raw(value)}")
      RunJobs.Progress.lift.carried(
        carry(s"enrich-source [[${key.shown}]] (agent run ${record.row.id.shown.take(8)}): $changed$waiting$item")
      )
    private[Services] def document(value: RunJobs.Progress): Checkpoint.Output =
      Checkpoint.Output.lift.carried(carry(writeToString(raw(value))))
    private def normalized(value: String): String =
      value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim
    private def surname(value: String): String =
      val text = value.trim
      normalized(if text.contains(',') then text.takeWhile(_ != ',') else text.split("\\s+").lastOption.getOrElse(text))
    private[Services] def compared(loaded: EnrichSource.Loaded, work: Work): Vector[EnrichmentCheck.Text] =
      val title = work.title
        .filter(value => normalized(raw(value)) != normalized(raw(loaded.title)))
        .map(value => s"title differs from the upstream record: \"${raw(value)}\"")
      val year = work.year.flatMap(value =>
        loaded.year
          .filter(_ != value)
          .map(ours => s"year ${ours.shown} differs from the upstream record's ${value.shown}")
      )
      val missing = Option
        .when(loaded.year.isEmpty)(work.year.map(value => s"no year recorded; the upstream record says ${value.shown}"))
        .flatten
      val author = work.authors.headOption
        .filter(value =>
          loaded.authors.nonEmpty && !loaded.authors.map(value => surname(raw(value))).contains(surname(raw(value)))
        )
        .map(value => s"the upstream first author ${raw(value).trim} is not among the recorded authors")
      val keyYear = "(\\d{4})[a-z]?_".r
        .findFirstMatchIn(loaded.citekey.shown)
        .flatMap(found => Option(found.group(1)).flatMap(_.toLongOption))
      val mismatch = work.year
        .orElse(loaded.year)
        .flatMap(year =>
          keyYear
            .filter(number => BigInt(number) != year.signed)
            .map(number =>
              s"citekey year: ${number.toString} differs from ${year.shown} — rename the source by hand if the record is right"
            )
        )
      (title.toVector ++ year ++ missing ++ author ++ mismatch).map(value =>
        EnrichmentCheck.Text.lift.carried(carry(value))
      )
