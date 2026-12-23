package com.histmersion
package domain.research.workflows

import domain.automation.agents.{Checkpoint, RunApprovals, RunOptions, RunService, RunSteps}
import domain.automation.approvals.ApprovalService
import domain.automation.goals.{GoalRecordService, StoredGoal}
import domain.automation.subjects.{AgentRun, Approval, Goal, OpenWork, Proposal, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.citations.CitationService
import domain.library.search.{Filter, Search, SearchService}
import domain.research.articles.{Article, ArticleService, Coverage, PutControllers, Slug, WritingService}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

final class CompiledArticles(
    settings: Live[CompileArticle.Settings],
    options: RunOptions.Reader,
    site: CompiledArticles.Site,
    children: CompileArticle.Children,
    clock: Clock
) extends CompileArticle.Owner:
  import CompiledArticles.*

  def snapshot(record: RunService.Record): Either[Problems, CompileArticle.Snapshot] =
    reading(record, Grant.ResearchRead) {
      for
        asked <- Slug.parsed(Slug.Asked.lift.carried(record.row.target)).left.map(PutControllers.refused)
        slug <- site.articles.canonical(asked)
        stored <- site.articles.load(slug)
        read <- options.read(record.row.params)
        stated <- Article.Filter.normalised(Words.stated(read))
        snapshot <- stored match
          case Some(article) =>
            Article.Filter.normalised(Words.titled(article.title)).map { titled =>
              val filter = stated.orElse(article.filter).orElse(titled)
              CompileArticle.Snapshot(
                slug = article.slug,
                mode = CompileDraft.Mode.Extend,
                title = article.title,
                kind = Article.Kind.word(article.kind),
                body = article.body,
                updatedAt = Some(article.updated),
                filter = filter,
                tags = filter.fold(Vector.empty[Article.Tag])(_.tags),
                reasons = article.reasons.toVector
                  .flatMap((target, reason) => target.citekey.map(CompileDraft.Reason(_, reason)))
                  .sortBy(reason => Words.key(reason.citekey))
              )
            }
          case None =>
            for (title, filter) <- created(slug, read, stated)
            yield CompileArticle.Snapshot(
              slug = slug,
              mode = CompileDraft.Mode.Create,
              title = title,
              kind = read.kind.fold(Words.concept)(Words.kind),
              body = Words.blank,
              updatedAt = None,
              filter = Some(filter),
              tags = filter.tags,
              reasons = Vector.empty
            )
      yield snapshot
    }

  def admitted(request: RunService.Request): Either[Problems, Unit] =
    site.authorizer
      .lend(Grant.ResearchRead, request.starter.getOrElse(Principal.Anonymous)) {
        for
          asked <- Slug.parsed(Slug.Asked.lift.carried(request.target)).left.map(PutControllers.refused)
          slug <- site.articles.canonical(asked)
          stored <- site.articles.load(slug)
          read <- options.read(request.params)
          stated <- Article.Filter.normalised(Words.stated(read))
          _ <- stored.fold(created(slug, read, stated).map(_ => ()))(_ => Right(()))
        yield ()
      }
      .flatten

  private def created(
      slug: Slug,
      read: RunOptions,
      stated: Option[Article.Filter]
  ): Either[Problems, (Article.Title, Article.Filter)] =
    for
      title <- read.title.map(Words.title).toRight(NonEmptyVector.one(CompileArticle.Refused.Untitled(slug)))
      filter <- stated.toRight(NonEmptyVector.one(CompileArticle.Refused.Unfiltered(slug)))
    yield (title, filter)

  def found(
      record: RunService.Record,
      snapshot: CompileArticle.Snapshot,
      observations: RunSteps.Observations
  ): Either[Problems, CompileArticle.Found] =
    val most = settings.current.maxSources
    for
      selected <- reading(record, Grant.LibraryRead) {
        for
          asked <- snapshot.filter.fold[Either[Problems, Filter]](Right(Filter.everything))(
            Coverage.selecting(snapshot.slug, _)
          )
          first <- Search.Selection.Most.lift.parsed(most).left.map(PutControllers.refused)
          found <- site.search.selection(asked, first)
        yield found
      }
      facts = selected.sources.map(source =>
        CompileEvidence.Fact(source.citekey, source.title, source.year, source.status)
      )
      total = CompileEvidence.Count.lift.carried(selected.total)
      line = Words.line(snapshot.filter)
      _ <-
        if CompileEvidence.Count.number(total) > facts.size then
          observations.warning(Words.truncated(line, total, facts.size))
        else Right(())
    yield
      val already = snapshot.body.targets.flatMap(_.citekey).toSet ++ snapshot.reasons.map(_.citekey)
      CompileArticle.Found(line, total, facts, facts.map(_.citekey).filterNot(already))

  def evidence(
      record: RunService.Record,
      found: CompileArticle.Found,
      extracted: Vector[CompileEvidence.Extracted]
  ): Either[Problems, CompileEvidence.Evidence] =
    reading(record, Grant.LibraryRead)(site.citations.disagreeing(found.sources.map(_.citekey).toSet)).map(links =>
      CompileEvidence.evidence(found.filter, found.total, found.sources, extracted, links)
    )

  def warned(observations: RunSteps.Observations, lines: Vector[CompileEvidence.Text]): Either[Problems, Unit] =
    lines.foldLeft[Either[Problems, Unit]](Right(())) { (done, line) =>
      done.flatMap(_ => observations.warning(RunJobs.Warning.lift.carried(line)))
    }

  def approval(record: RunService.Record, drafted: CompileDraft.Drafted): ApprovalService.Proposed =
    ApprovalService.Proposed(
      kind = Publish,
      subject = Subject.lift.carried(drafted.slug),
      run = None,
      seq = None,
      payload = site.proposals.subject(Proposal.Published(Words.draft(drafted)))
    )

  def write(
      record: RunService.Record,
      snapshot: CompileArticle.Snapshot,
      drafted: CompileDraft.Drafted,
      decided: RunApprovals.Decided,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using creator: Creator): Either[Problems, CompileArticle.Written] =
    if decided.approved == RunApprovals.Approved.no then Right(unwritten("the draft was rejected"))
    else
      drafted.mode match
        case CompileDraft.Mode.Create =>
          reading(record, Grant.ResearchRead)(site.articles.load(snapshot.slug)).flatMap {
            case Some(_) =>
              task(record, snapshot.slug, Words.taken, writes, observations)
                .map(_ => unwritten("the slug was taken meanwhile"))
            case None =>
              writes.write(Words.payload(drafted))(
                site.authorizer
                  .lend(Grant.ResearchWrite, principal(record))(
                    site.writing.put(snapshot.slug, Words.put(snapshot, drafted), WritingService.Gate.Lenient, creator)
                  )
                  .flatten
                  .map(_ => CompileArticle.Written(CompileArticle.Wrote.Written, Words.why("created"), None))
              )(unwritten(Dry))
          }
        case CompileDraft.Mode.Extend =>
          reading(record, Grant.ResearchRead)(site.articles.load(snapshot.slug)).flatMap { stored =>
            if stored.map(_.updated) != snapshot.updatedAt then
              task(record, snapshot.slug, Words.changed, writes, observations)
                .map(_ => unwritten("the article changed meanwhile"))
            else
              writes.write(Words.payload(drafted))(
                site.authorizer
                  .lend(Grant.ResearchWrite, principal(record)) {
                    site.writing
                      .patch(snapshot.slug, Words.patch(snapshot, drafted), WritingService.Gate.Lenient, creator)
                      .flatMap(_ => site.articles.versions(snapshot.slug, Article.Version.Most(1)))
                      .map(saved =>
                        CompileArticle.Written(
                          CompileArticle.Wrote.Written,
                          Words.why("appended"),
                          saved.headOption.map(_.id)
                        )
                      )
                  }
                  .flatten
              )(unwritten(Dry))
          }

  def review(
      record: RunService.Record,
      snapshot: CompileArticle.Snapshot,
      written: CompileArticle.Written,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, Option[AgentRun.Id]] =
    val read = options.read(record.row.params).toOption
    val chained = read.flatMap(_.chainReview) match
      case Some(RunOptions.Switch.On)  => true
      case Some(RunOptions.Switch.Off) => false
      case None                        => settings.current.review == CompileArticle.Review.Chained
    if written.written != CompileArticle.Wrote.Written || !chained then Right(None)
    else
      val request = RunService.Request(
        pipeline = RunJobs.Pipeline.lift.carried(ReviewArticle.definition.id),
        target = RunJobs.Target.lift.carried(snapshot.slug),
        params = Words.reviewParams(read.fold(Vector.empty[RunOptions.Model])(_.modelFor)),
        dry = RunJobs.Dry.No,
        starter = record.row.starter,
        specification = RunJobs.Specification.empty
          .modify(_.model)
          .setTo(record.row.specification.model)
          .modify(_.goal)
          .setTo(record.row.specification.goal)
          .modify(_.parent)
          .setTo(Some(record.row.id))
          .modify(_.origin)
          .setTo(Some(RunJobs.Origin("run")))
      )
      children.started(record, request) match
        case Right(run)     => Right(Some(Words.agentRun(run)))
        case Left(problems) => observations.warning(Words.unreviewed(problems)).map(_ => None)

  def closed(
      record: RunService.Record,
      closing: CompileArticle.Closing,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using creator: Creator): Either[Problems, RunJobs.Progress] =
    val line = Words.closing(closing, Words.run(record))
    for
      _ <- closing match
        case CompileArticle.Closing.Drafted(drafted, written, _) if written.written == CompileArticle.Wrote.Written =>
          linked(record, drafted.slug, writes, observations)
        case CompileArticle.Closing.Drafted(_, _, _) | CompileArticle.Closing.Nothing(_, _) |
            CompileArticle.Closing.Unverified(_, _) =>
          Right(())
      _ <- writes.write(Words.document(line))(
        site.queues
          .addition(Words.item(QueueItem.List.Log, line, Some(QueueItem.Topic.day(clock)), record))
          .map(_ => ())
      )(())
      _ <- observations.finished(line, None)
    yield line

  private def linked(
      record: RunService.Record,
      slug: Slug,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using creator: Creator): Either[Problems, Unit] =
    record.row.specification.goal.fold[Either[Problems, Unit]](Right(())) { goal =>
      writes.write(Words.linkPayload(goal, slug))(
        site.goals
          .link(
            Goal.Slug.lift.carried(goal),
            Goal.Link.Kind.Article,
            Subject.lift.carried(slug),
            Some(StoredGoal.Notes("compiled by an agent run"))
          )(using creator)
          .map(_ => ())
      )(()) match
        case Right(())      => Right(())
        case Left(problems) => observations.warning(Words.unlinked(problems))
    }

  private def task(
      record: RunService.Record,
      slug: Slug,
      why: String,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, Unit] =
    val line = Words.task(slug, why = why, run = Words.run(record))
    for
      _ <- observations.warning(RunJobs.Warning.lift.carried(Words.progress(why)))
      _ <- writes.write(Words.document(line))(
        site.queues.addition(Words.item(QueueItem.List.Tasks, line, Some(Words.topic), record)).map(_ => ())
      )(())
    yield ()

  private def unwritten(why: String): CompileArticle.Written =
    CompileArticle.Written(CompileArticle.Wrote.Unwritten, Words.why(why), None)

  private def reading[A](record: RunService.Record, grant: Grant[?])(
      work: => Either[Problems, A]
  ): Either[Problems, A] =
    site.authorizer.lend(grant, principal(record))(work).flatten

  private def principal(record: RunService.Record): Principal = record.row.starter.getOrElse(Principal.Anonymous)

object CompiledArticles:
  final case class Site(
      articles: ArticleService,
      writing: WritingService,
      search: SearchService,
      citations: CitationService,
      proposals: ApprovalService.Proposals,
      queues: QueueService,
      goals: GoalRecordService,
      authorizer: Authorizer
  )

  private def Publish: Approval.Kind = Approval.Kind("article-publish")
  private def Dry: String = "dry run: nothing was written"

  private object Words extends Newtype[String, Pure]:
    private def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    private def open(value: String): OpenWork.Text = OpenWork.Text.lift.carried(carry(value))

    private[CompiledArticles] def key(citekey: Citekey): String = raw(citekey)
    private[CompiledArticles] def why(value: String): CompileArticle.Why = CompileArticle.Why.lift.carried(carry(value))
    private[CompiledArticles] def progress(value: String): RunJobs.Progress =
      RunJobs.Progress.lift.carried(carry(value))
    private[CompiledArticles] def title(text: RunOptions.Text): Article.Title = Article.Title.lift.carried(text)
    private[CompiledArticles] def kind(text: RunOptions.Text): Article.Kind.Word = Article.Kind.Word.lift.carried(text)
    private[CompiledArticles] def concept: Article.Kind.Word = Article.Kind.Word.lift.carried(carry("concept"))
    private[CompiledArticles] def blank: Article.Body = Article.Body.lift.carried(carry(""))
    private[CompiledArticles] def topic: QueueItem.Topic = QueueItem.Topic.lift.carried(carry("agent compile"))
    private[CompiledArticles] def run(record: RunService.Record): String = record.row.id.shown.take(8)
    private[CompiledArticles] def agentRun(record: RunService.Record): AgentRun.Id =
      AgentRun.Id.lift.carried(carry(record.row.id.shown))
    private[CompiledArticles] def taken: String =
      "an article with this slug was created while the draft waited; it was NOT overwritten"
    private[CompiledArticles] def changed: String =
      "the article changed while the draft waited for approval; the section was NOT appended — compile again"

    private[CompiledArticles] def stated(read: RunOptions): Article.Filter =
      Article.Filter(
        query = read.query.map(query => Article.Filter.Query.lift.carried(query)),
        topics = read.topics.getOrElse(Vector.empty).map(topic => Article.Filter.Topic.lift.carried(topic)),
        tags = read.tags.getOrElse(Vector.empty).map(tag => Article.Tag.lift.carried(tag)),
        status = Vector.empty,
        places = Vector.empty,
        authors = Vector.empty,
        from = None,
        to = None,
        extraQueries = Vector.empty
      )

    private[CompiledArticles] def titled(title: Article.Title): Article.Filter =
      Article.Filter(
        query = Some(Article.Filter.Query.lift.carried(title)),
        topics = Vector.empty,
        tags = Vector.empty,
        status = Vector.empty,
        places = Vector.empty,
        authors = Vector.empty,
        from = None,
        to = None,
        extraQueries = Vector.empty
      )

    private[CompiledArticles] def line(filter: Option[Article.Filter]): CompileEvidence.Line =
      val parts = filter.toVector.flatMap(chosen =>
        Vector(
          chosen.query.map(query => s"query: \"${raw(query)}\""),
          Option.when(chosen.topics.nonEmpty)(s"topics:[${chosen.topics.map(raw(_)).mkString(", ")}]"),
          Option.when(chosen.tags.nonEmpty)(s"tags:[${chosen.tags.map(raw(_)).mkString(", ")}]")
        ).flatten
      )
      CompileEvidence.Line.lift.carried(carry(s"search {${parts.mkString(", ")}}"))

    private[CompiledArticles] def truncated(
        line: CompileEvidence.Line,
        total: CompileEvidence.Count,
        read: Int
    ): RunJobs.Warning =
      RunJobs.Warning.lift.carried(
        carry(s"filter: ${raw(line)} → ${total.shown}; only the first $read are read (agents.compile.max-sources)")
      )

    private[CompiledArticles] def draft(drafted: CompileDraft.Drafted): Proposal.Draft =
      Proposal.Draft(
        slug = Subject.lift.carried(drafted.slug),
        mode = open(drafted.mode match
          case CompileDraft.Mode.Create => "create"
          case CompileDraft.Mode.Extend => "extend"),
        title = OpenWork.Text.lift.carried(drafted.title),
        kind = OpenWork.Text.lift.carried(drafted.kind),
        text = OpenWork.Text.lift.carried(drafted.text),
        summary = drafted.summary.map(OpenWork.Text.lift.carried(_)),
        section = drafted.section.map(OpenWork.Text.lift.carried(_)),
        cited = drafted.cited.map(Subject.lift.carried(_)),
        notUsed = drafted.notUsed.map(Subject.lift.carried(_)),
        problems = drafted.problems.map(OpenWork.Text.lift.carried(_)),
        filter = OpenWork.Text.lift.carried(drafted.filter),
        reasons = drafted.reasons.map(reason =>
          Proposal.Reason(Subject.lift.carried(reason.citekey), OpenWork.Text.lift.carried(reason.reason))
        )
      )

    private[CompiledArticles] def reasons(reasons: Vector[CompileDraft.Reason]): Vector[Article.Put.Reason] =
      reasons.map(reason => Article.Put.Reason(Article.Put.Reason.Name.lift.carried(reason.citekey), reason.reason))

    private[CompiledArticles] def put(
        snapshot: CompileArticle.Snapshot,
        drafted: CompileDraft.Drafted
    ): Article.Put.Asked =
      Article.Put.Asked(
        title = drafted.title,
        kind = drafted.kind,
        body = drafted.text,
        summary = drafted.summary,
        tags = snapshot.tags,
        regions = Vector.empty,
        start = None,
        end = None,
        filter = snapshot.filter,
        reasons = reasons(drafted.reasons)
      )

    private[CompiledArticles] def patch(
        snapshot: CompileArticle.Snapshot,
        drafted: CompileDraft.Drafted
    ): Article.Patch.Asked =
      val stale = snapshot.reasons
        .filter(reason => drafted.cited.contains(reason.citekey))
        .map(reason =>
          Article.Put
            .Reason(Article.Put.Reason.Name.lift.carried(reason.citekey), Article.Rationale.lift.carried(carry("")))
        )
      Article.Patch.Asked(
        title = None,
        summary = None,
        body = None,
        append = Some(drafted.text),
        section = drafted.section,
        tags = None,
        regions = None,
        period = None,
        kind = None,
        expected = snapshot.updatedAt,
        filter = snapshot.filter,
        reasons = reasons(drafted.reasons) ++ stale,
        critiques = Vector.empty
      )

    private[CompiledArticles] def payload(drafted: CompileDraft.Drafted): Checkpoint.Output =
      Checkpoint.Output.lift.carried(
        carry(
          s"{\"slug\":${quoted(raw(drafted.slug))},\"text\":${quoted(raw(drafted.text))}," +
            s"\"section\":${drafted.section.fold("null")(section => quoted(raw(section)))}}"
        )
      )

    private[CompiledArticles] def linkPayload(goal: RunJobs.Goal, slug: Slug): Checkpoint.Output =
      Checkpoint.Output.lift.carried(
        carry(s"{\"goal\":${quoted(raw(goal))},\"kind\":\"article\",\"ref\":${quoted(raw(slug))}}")
      )

    private[CompiledArticles] def document(line: RunJobs.Progress): Checkpoint.Output =
      Checkpoint.Output.lift.carried(carry(writeToString(raw(line))))

    private def quoted(text: String): String = writeToString(text)

    private[CompiledArticles] def reviewParams(models: Vector[RunOptions.Model]): RunJobs.Document =
      val reviewing = ReviewArticle.definition.roles.toSet
      val overrides = models
        .filter(chosen => reviewing.contains(chosen.role))
        .map(chosen =>
          val chain = chosen.model.models.map(model => raw(model.wire)).mkString(">")
          s"{\"role\":${quoted(raw(chosen.role.name))},\"model\":${quoted(chain)}}"
        )
      RunJobs.Document.lift.carried(
        carry(
          if overrides.isEmpty then "{\"fix\":true}" else s"{\"fix\":true,\"modelFor\":[${overrides.mkString(",")}]}"
        )
      )

    private[CompiledArticles] def unreviewed(problems: Problems): RunJobs.Warning =
      RunJobs.Warning.lift.carried(
        carry(
          s"review: no review-article run started — ${problems.toVector.map(_.toString).mkString("; ")}; run it by hand"
        )
      )

    private[CompiledArticles] def unlinked(problems: Problems): RunJobs.Warning =
      RunJobs.Warning.lift.carried(
        carry(s"goal: the article was not linked — ${problems.toVector.map(_.toString).mkString("; ")}")
      )

    private[CompiledArticles] def task(slug: Slug, why: String, run: String): RunJobs.Progress =
      progress(s"compile-article [[${raw(slug)}]]: $why (agent run $run)")

    private[CompiledArticles] def item(
        list: QueueItem.List,
        line: RunJobs.Progress,
        topic: Option[QueueItem.Topic],
        record: RunService.Record
    ): QueueItem.Addition =
      QueueItem.Addition(
        list = list,
        text = QueueItem.Text.lift.carried(line),
        topic = topic,
        status = QueueItem.Status.Open,
        reason = None,
        createdAt = None,
        goal = record.row.specification.goal.map(Goal.Slug.lift.carried(_)),
        job = Some(QueueItem.Job.lift.carried(carry(record.row.id.shown)))
      )

    private[CompiledArticles] def closing(closing: CompileArticle.Closing, run: String): RunJobs.Progress =
      closing match
        case CompileArticle.Closing.Nothing(snapshot, found) =>
          progress(
            s"compile-article [[${raw(snapshot.slug)}]]: nothing new — the filter (${raw(found.filter)} → " +
              s"${found.total.shown}) returns no source the article does not already cite (agent run $run)"
          )
        case CompileArticle.Closing.Unverified(snapshot, found) =>
          progress(
            s"compile-article [[${raw(snapshot.slug)}]]: no claim of the ${found.toExtract.size} " +
              s"source(s) could be verified; nothing drafted (agent run $run)"
          )
        case CompileArticle.Closing.Drafted(drafted, written, review) =>
          val what = drafted.mode match
            case CompileDraft.Mode.Create => s"compiled a new article from ${drafted.cited.size} source(s)"
            case CompileDraft.Mode.Extend =>
              s"appended a section${drafted.section.fold("")(section => s" under '${raw(section)}'")} citing " +
                s"${drafted.cited.size} source(s)"
          val outcome =
            if written.written == CompileArticle.Wrote.Written then what else s"nothing written — ${raw(written.why)}"
          progress(
            s"compile-article [[${raw(drafted.slug)}]]: $outcome" +
              review.fold("")(child => s"; review run ${raw(child).take(8)} started") + s" (agent run $run)"
          )
