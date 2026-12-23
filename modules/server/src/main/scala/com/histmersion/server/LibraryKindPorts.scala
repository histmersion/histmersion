package com.histmersion
package server

import domain.automation.agents.RunService
import domain.automation.managers.Manager
import domain.automation.subjects.{Goal, SubjectService}
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.findings.Finding
import domain.library.managers.{EnrichKind, WatchKind}
import domain.library.sources.SourceService
import domain.library.workflows.{AutoEnrich, EnrichSource}
import domain.research.articles.{ArticleService, CritiqueService, Slug}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

final class LibraryKindPorts(
    sources: SourceService,
    articles: ArticleService,
    subjects: SubjectService,
    runs: Option[RunService]
) extends EnrichKind.Sources,
      WatchKind.Goals:
  def current(citekey: Citekey): Either[Problems, Option[Citekey]] = sources.current(citekey)

  def enriched(citekey: Citekey): Either[Problems, Option[EnrichKind.Enriched]] =
    rationale(citekey).map(_.map(LibraryKindPorts.Text.enriched))

  private def rationale(citekey: Citekey): Either[Problems, Option[AutoEnrich.Rationale]] =
    for
      source <- sources.get(citekey)
      findings <- sources.findings(source.citekey)
      previous <- runs.fold[Either[Problems, Option[RunService.Record]]](Right(None))(
        _.previous(
          RunJobs.Pipeline.lift.rewrapped(EnrichSource.definition.id),
          RunJobs.Target.lift.carried(source.citekey)
        )
      )
    yield AutoEnrich.enrichedBy(
      AutoEnrich.Facts(
        Finding.Count.of(findings),
        source.notes,
        previous.toVector.map(run => AutoEnrich.PriorRun(run.row.id, run.state, run.row.dry))
      )
    )

  def cited(target: Manager.Item.Target): Either[Problems, Option[Vector[Citekey]]] =
    Slug.parsed(Slug.Asked.lift.carried(target)).toOption match
      case Some(asked) =>
        articles.canonical(asked).flatMap(articles.load).flatMap {
          case Some(article) => CritiqueService.cited(sources, article).map(Some(_))
          case None          => linked(target)
        }
      case None => linked(target)

  private def linked(target: Manager.Item.Target): Either[Problems, Option[Vector[Citekey]]] =
    Goal.Slug.lift.parsed(target).toOption match
      case None       => Right(None)
      case Some(slug) =>
        subjects.goal(slug).flatMap {
          case None       => Right(None)
          case Some(goal) =>
            subjects
              .links(goal.slug)
              .map(links =>
                Some(
                  links
                    .filter(_.kind == Goal.Link.Kind.Source)
                    .sorted(using Goal.Link.listed)
                    .flatMap(link => Citekey.lift.parsed(link.ref).toOption)
                )
              )
        }

  def goal(slug: Goal.Slug): Either[Problems, Option[Goal.Slug]] = subjects.goal(slug).map(_.map(_.slug))

object LibraryKindPorts:
  private object Text extends Newtype[String, Pure]:
    def enriched(why: AutoEnrich.Rationale): EnrichKind.Enriched = EnrichKind.Enriched.lift.carried(carry(why match
      case AutoEnrich.Rationale.Findings(count) => s"it has ${count.shown} finding(s)"
      case AutoEnrich.Rationale.Notes           => "it has notes"
      case AutoEnrich.Rationale.RunLive(run)    => s"enrich-source run ${run.id.shown} is ${run.state.wire.shown}"))
