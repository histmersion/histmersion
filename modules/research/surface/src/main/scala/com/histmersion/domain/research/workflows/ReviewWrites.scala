package com.histmersion
package domain.research.workflows

import domain.automation.agents.{Checkpoint, RunService, RunSteps}
import domain.automation.approvals.{ApprovalService, DecisionPolicy, DecisionState}
import domain.automation.subjects.AgentRun
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.research.articles.review.{Ledger, LedgerService}
import domain.research.articles.{Article, ArticleService, Critique, Slug, WritingService}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.jobs.RunJobs
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final class ReviewWrites(
    articles: ArticleService,
    writing: WritingService,
    ledgers: LedgerService,
    approvals: ApprovalService,
    proposals: ApprovalService.Proposals,
    settlement: ApprovalService.Effects,
    policy: Live[DecisionPolicy],
    codecs: ReviewArticle.Codecs,
    authorizer: Authorizer
):
  import ReviewWrites.*

  def ledger(record: RunService.Record, ledger: Ledger, writes: RunSteps.Writes)(using
      creator: Creator
  ): Either[Problems, Ledger] =
    writes.write(codecs.ledger.write(ledger))(
      authorizer.lend(Grant.ResearchWrite, starter(record))(ledgers.put(ledger, creator)).flatten
    )(ledger)

  def reasons(
      record: RunService.Record,
      slug: Slug,
      asides: Vector[ReviewArticle.Aside],
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using creator: Creator): Either[Problems, Unit] =
    if asides.isEmpty then Right(())
    else
      val stored = writes.write(Text.payload(asides))(
        authorizer
          .lend(Grant.ResearchWrite, starter(record))(
            writing.patch(slug, Text.critiques(asides), WritingService.Gate.Lenient, creator)
          )
          .flatten
          .map(_ => ())
      )(())
      stored.fold(problems => observations.warning(Text.unstored(problems)), Right(_))

  def propose(record: RunService.Record, merged: ReviewArticle.Merged, observations: RunSteps.Observations)(using
      Creator
  ): Either[Problems, Vector[ReviewArticle.Line]] =
    merged.proposals.foldLeft[Either[Problems, Vector[ReviewArticle.Line]]](Right(Vector.empty)) { (done, proposal) =>
      done.flatMap(lines =>
        authorizer
          .lend(Grant.ResearchWrite, starter(record)) {
            approvals
              .propose(
                ApprovalService.Proposed(
                  kind = proposal.kind,
                  subject = proposal.citekey,
                  run = Some(Text.run(record)),
                  seq = None,
                  payload = proposals.source(proposal),
                  details = ApprovalService.Details(
                    citekey = Some(proposal.citekey),
                    status = proposal.status,
                    current = None,
                    edgeKind = proposal.edgeKind,
                    target = proposal.target
                  )
                ),
                if RunJobs.Origin.mode(record.row.specification.origin) == RunJobs.Origin.Mode.Manual then
                  policy.current.modify(_.authority).setTo(Set(proposal.kind))
                else policy.current.modify(_.authority).setTo(Set.empty)
              )(settlement)
          }
          .flatten
          .flatMap { opened =>
            val line = Text.proposed(opened, proposal)
            val warned = opened.state match
              case DecisionState.Open | DecisionState.Failed =>
                observations.warning(RunJobs.Warning.lift.carried(line))
              case DecisionState.Approved | DecisionState.Rejected => Right(())
            warned.map(_ => lines :+ line)
          }
      )
    }

  def patch(
      record: RunService.Record,
      snapshot: ReviewArticle.Snapshot,
      fix: ReviewArticle.Fix,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using creator: Creator): Either[Problems, ReviewArticle.Patched] =
    val changed = Text.changed(before = snapshot.body, after = fix.body)
    val asides = Text.fixerAsides(fix)
    if !changed && fix.reasons.isEmpty && asides.isEmpty then Right(unwritten)
    else
      authorizer
        .lend(Grant.ResearchRead, starter(record))(articles.load(snapshot.slug))
        .flatten
        .flatMap { stored =>
          if stored.map(_.updated) != snapshot.updatedAt then conflicted(observations)
          else written(record, snapshot, fix, asides, changed, writes)
        }

  private def conflicted(observations: RunSteps.Observations): Either[Problems, ReviewArticle.Patched] =
    observations
      .warning(Text.conflict)
      .map(_ =>
        ReviewArticle.Patched(ReviewArticle.Patched.Written.Unwritten, None, ReviewArticle.Patched.Conflict.Conflict)
      )

  private def written(
      record: RunService.Record,
      snapshot: ReviewArticle.Snapshot,
      fix: ReviewArticle.Fix,
      asides: Vector[ReviewArticle.Aside],
      changed: Boolean,
      writes: RunSteps.Writes
  )(using creator: Creator): Either[Problems, ReviewArticle.Patched] =
    val asked = Article.Patch.Asked(
      title = None,
      summary = None,
      body = Option.when(changed)(fix.body),
      append = None,
      section = None,
      tags = None,
      regions = None,
      period = None,
      kind = None,
      expected = snapshot.updatedAt,
      filter = None,
      reasons = fix.reasons.map(reason => Article.Put.Reason(Text.name(reason), reason.text)),
      critiques = Text.critiques(asides).critiques
    )
    writes.write(Text.patchPayload(snapshot, fix))(
      authorizer
        .lend(Grant.ResearchWrite, starter(record)) {
          writing.patch(snapshot.slug, asked, WritingService.Gate.Lenient, creator).flatMap { _ =>
            articles
              .versions(snapshot.slug, Article.Version.Most(1))
              .map(saved =>
                ReviewArticle.Patched(
                  ReviewArticle.Patched.Written.Written,
                  saved.headOption.map(_.id),
                  ReviewArticle.Patched.Conflict.Clean
                )
              )
          }
        }
        .flatten
    )(unwritten)

  private def starter(record: RunService.Record): Principal = record.row.starter.getOrElse(Principal.Anonymous)

object ReviewWrites:
  private def unwritten: ReviewArticle.Patched =
    ReviewArticle.Patched(ReviewArticle.Patched.Written.Unwritten, None, ReviewArticle.Patched.Conflict.Clean)

  private object Text extends Newtype[String, Pure]:
    private[ReviewWrites] def run(record: RunService.Record): AgentRun.Id =
      AgentRun.Id.lift.carried(carry(record.row.id.shown))

    private[ReviewWrites] def changed(before: Article.Body, after: Article.Body): Boolean =
      before.shown.trim != after.shown.trim

    private[ReviewWrites] def name(reason: ReviewArticle.Fix.Reason): Article.Put.Reason.Name =
      Article.Put.Reason.Name.lift.carried(reason.citekey)

    private[ReviewWrites] def fixerAsides(fix: ReviewArticle.Fix): Vector[ReviewArticle.Aside] =
      (fix.setAside.map(aside =>
        ReviewArticle.Aside(aside.pair, Article.Rationale.lift.carried(aside.reason), Some(setter("fixer")))
      ) ++ fix.pairsAside.map(_.modify(_.by).setTo(Some(setter("fixer")))))
        .distinctBy(aside => (aside.pair.src, aside.pair.dst))

    private[ReviewWrites] def setter(role: String): Critique.Setter = Critique.Setter.lift.carried(carry(role))

    private[ReviewWrites] def critiques(asides: Vector[ReviewArticle.Aside]): Article.Patch.Asked =
      Article.Patch.Asked(
        title = None,
        summary = None,
        body = None,
        append = None,
        section = None,
        tags = None,
        regions = None,
        period = None,
        kind = None,
        expected = None,
        filter = None,
        reasons = Vector.empty,
        critiques = asides.map(aside =>
          Critique.Asked(
            src = Critique.Name.lift.carried(aside.pair.src),
            dst = Critique.Name.lift.carried(aside.pair.dst),
            text = aside.reason,
            by = aside.by
          )
        )
      )

    private[ReviewWrites] def payload(asides: Vector[ReviewArticle.Aside]): Checkpoint.Output =
      Checkpoint.Output.lift.carried(
        carry(
          asides
            .map(aside =>
              s"{\"src\":${quoted(aside.pair.src.shown)},\"dst\":${quoted(aside.pair.dst.shown)},\"reason\":${quoted(aside.reason.shown)}}"
            )
            .mkString("{\"critiqueReasons\":[", ",", "]}")
        )
      )

    private[ReviewWrites] def patchPayload(
        snapshot: ReviewArticle.Snapshot,
        fix: ReviewArticle.Fix
    ): Checkpoint.Output =
      Checkpoint.Output.lift.carried(
        carry(
          s"{\"slug\":${quoted(snapshot.slug.shown)},\"body\":${quoted(fix.body.shown)}," +
            s"\"ifUpdatedAt\":${snapshot.updatedAt.fold("null")(at => quoted(at.shown))}}"
        )
      )

    private def quoted(text: String): String =
      "\"" + text.flatMap {
        case '"'                      => "\\\""
        case '\\'                     => "\\\\"
        case '\n'                     => "\\n"
        case '\r'                     => "\\r"
        case '\t'                     => "\\t"
        case control if control < ' ' => f"\\u${control.toInt}%04x"
        case other                    => other.toString
      } + "\""

    private[ReviewWrites] def proposed(
        opened: ApprovalService.Record,
        proposal: ApprovalService.SourceProposal
    ): ReviewArticle.Line =
      val what = proposal.kind.shown match
        case "edge" =>
          s"edge [[${proposal.citekey.shown}]] ${proposal.edgeKind.fold("")(_.shown)} [[${proposal.target.fold("")(_.shown)}]]"
        case _ => s"status of [[${proposal.citekey.shown}]] → ${proposal.status.fold("")(_.shown)}"
      val line = opened.state match
        case DecisionState.Open     => s"approval ${opened.id.shown} waits for a person: $what"
        case DecisionState.Approved => s"approval ${opened.id.shown} applied: $what"
        case DecisionState.Rejected => s"approval ${opened.id.shown} rejected: $what"
        case DecisionState.Failed   => s"proposal not applied: $what"
      ReviewArticle.Line.lift.carried(carry(line))

    private[ReviewWrites] def unstored(problems: Problems): RunJobs.Warning =
      RunJobs.Warning.lift.carried(
        carry(s"critique reasons not stored: ${problems.toVector.map(_.toString).mkString("; ")}")
      )

    private[ReviewWrites] def conflict: RunJobs.Warning =
      RunJobs.Warning.lift.carried(carry("the article changed while the fixer worked; the fix was not written"))
