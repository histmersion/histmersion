package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunSteps
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.library.sources.Source
import domain.research.articles.review.Ledger
import domain.research.articles.{Article, Draft, Slug}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

object CompileDraft:
  enum Mode derives CanEqual:
    case Create, Extend

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  final case class ReasonAnswer(citekey: Text, reason: Text) derives CanEqual

  final case class Answer(
      title: Text,
      summary: Text,
      body: Text,
      section: Option[Text],
      reasons: Vector[ReasonAnswer]
  ) derives CanEqual

  final case class Reason(citekey: Citekey, reason: Article.Rationale) derives CanEqual

  final case class Drafted(
      slug: Slug,
      mode: Mode,
      title: Article.Title,
      kind: Article.Kind.Word,
      text: Article.Body,
      summary: Option[Article.Summary],
      section: Option[Article.Patch.Section],
      cited: Vector[Citekey],
      notUsed: Vector[Text],
      problems: Vector[Text],
      filter: CompileEvidence.Line,
      reasons: Vector[Reason]
  ) derives CanEqual

  final case class Corpus(checked: Draft.Checked, known: Set[Citekey], statuses: Map[Citekey, Source.Status])

  final case class Asked(
      slug: Slug,
      mode: Mode,
      title: Option[Article.Title],
      kind: Article.Kind.Word,
      current: Article.Body,
      evidence: CompileEvidence.Evidence,
      reasonChars: ReviewPanel.Count
  )

  def text(answer: Answer): Article.Body = Words.body(answer.body)

  def statusWord(status: Source.Status): Text = Words.text(Words.status(status))
  def confidenceWord(confidence: Finding.Confidence): Text =
    Words.text(confidence.toString.toLowerCase(Locale.ROOT))
  def edgeWord(kind: Edge.Kind): Text =
    Words.text(kind.toString.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT))

  def section(mode: Mode, answer: Answer): Option[Article.Patch.Section] =
    if mode == Mode.Extend then answer.section.flatMap(Words.section) else None

  def combined(mode: Mode, current: Article.Body, answer: Answer): Either[Problems, Article.Body] = mode match
    case Mode.Create => Right(text(answer))
    case Mode.Extend => current.appended(text(answer), section(mode, answer))

  def cited(body: Article.Body, known: Set[Citekey]): Vector[Citekey] =
    body.withoutNotUsed.targets.flatMap(_.citekey).filter(known).distinct

  def checked(
      answer: Answer,
      asked: Asked,
      corpus: Option[Corpus],
      round: RunSteps.Round
  ): Either[RunSteps.Feedback, Drafted] =
    val written = text(answer)
    val section = CompileDraft.section(asked.mode, answer)
    val title = asked.title.orElse(Words.title(answer.title)).getOrElse(Words.slugTitle(asked.slug))
    val newArticle =
      if asked.title.nonEmpty || asked.mode == Mode.Extend then Vector.empty
      else
        Vector(
          Option.when(Words.title(answer.title).isEmpty)("give the new article's title"),
          Option.when(Words.summary(answer.summary).isEmpty)("give the article's summary: one or two plain sentences")
        ).flatten
    val known = corpus.fold(Set.empty[Citekey])(_.known)
    val body = corpus.fold(written)(_.checked.after)
    val mechanical = corpus.toVector.flatMap(found =>
      ReviewPanel.mechanical(
        if asked.mode == Mode.Create then asked.kind else Words.index,
        found.checked.after,
        ReviewPanel.Sections.Generated,
        found.checked.issues,
        Vector.empty,
        Vector.empty
      )
    )
    val fatal = Vector(
      Option.when(Words.blank(written))("the text is empty"),
      Option.when(corpus.isEmpty)(Words.sectionless(section)),
      Option.when(corpus.exists(_.checked.fatal == Draft.Fatal.Fatal))(
        "the text links a citekey or article the corpus does not have, or escapes link brackets"
      ),
      Option.when(corpus.exists(_.checked.issues.exists(_.flaw == Draft.Flaw.SourcesCited)))(
        "a Sources cited section: code generates it"
      )
    ).flatten
    val citesHere = cited(written, known)
    val citesAll = cited(body, known).toSet
    val allowed = asked.evidence.used.toSet ++ cited(asked.current, known)
    val inFilter = asked.evidence.sources.map(_.citekey).toSet
    val stated = answer.reasons.map(reason => Words.reason(reason))
    val reasonProblems = stated.flatMap {
      case (None, reason)                           => Some(s"the reason '${Words.short(reason)}' names no citekey")
      case (Some(citekey), _) if !inFilter(citekey) => Some(Words.outside(citekey))
      case (Some(citekey), _) if citesAll(citekey)  => Some(Words.reasonForCited(citekey))
      case (Some(citekey), reason) if reason.trim.isEmpty => Some(Words.reasonless(citekey))
      case (Some(_), _)                                   => None
    }
    val writers = stated.collect {
      case (Some(citekey), reason) if inFilter(citekey) && !citesAll(citekey) && reason.trim.nonEmpty =>
        citekey -> Words.rationale(reason, asked.reasonChars)
    }.toMap
    val reasons = asked.evidence.notUsed
      .filterNot(omitted => citesAll(omitted.citekey))
      .map(omitted => omitted.citekey -> omitted.reason)
      .toMap ++ writers
    val unexplained = asked.evidence.used.filterNot(citekey => citesAll(citekey) || reasons.contains(citekey))
    val soft =
      mechanical
        .filterNot(finding => fatalFinding(finding))
        .map(Words.finding) ++
        citesHere.filterNot(allowed).map(Words.untabled) ++
        silent(body, corpus.fold(Map.empty[Citekey, Source.Status])(_.statuses), known) ++
        Option.when(citesHere.isEmpty)("the text cites no source").toVector ++
        newArticle ++ reasonProblems ++ unexplained.map(Words.unaccounted)
    val problems = fatal ++ soft
    if fatal.nonEmpty || (soft.nonEmpty && round == RunSteps.Round.More) then Left(Words.feedback(problems))
    else
      val sorted = reasons.toVector.sortBy((citekey, _) => Words.key(citekey))
      Right(
        Drafted(
          slug = asked.slug,
          mode = asked.mode,
          title = title,
          kind = asked.kind,
          text = written,
          summary = Words.summary(answer.summary),
          section = section,
          cited = citesHere,
          notUsed = sorted.map((citekey, reason) => Words.notUsed(citekey, reason)) ++
            unexplained.map(Words.unexplained),
          problems = soft.map(Words.text),
          filter = asked.evidence.filter,
          reasons = sorted.map((citekey, reason) => Reason(citekey, reason))
        )
      )

  def silent(body: Article.Body, statuses: Map[Citekey, Source.Status], known: Set[Citekey]): Vector[String] =
    val blocks = Words.blocks(body)
    cited(body, known).flatMap(citekey =>
      statuses
        .get(citekey)
        .filter(CompileEvidence.stated)
        .flatMap(status =>
          blocks
            .find(_.contains(s"[[${Words.key(citekey)}"))
            .filterNot(_.toLowerCase(Locale.ROOT).contains(Words.status(status)))
            .map(_ => Words.statusless(citekey, status))
        )
    )

  private def fatalFinding(finding: Ledger.Finding): Boolean =
    Words.findingText(finding).contains("is neither a citekey nor an article") ||
      Words.findingText(finding).contains("escaped link brackets") ||
      Words.findingText(finding).contains("Sources cited section")

  private object Words extends Newtype[String, Pure]:
    private def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))

    private[CompileDraft] def body(text: Text): Article.Body =
      Article.Body.lift.carried(carry(Option(text).fold("")(raw(_).trim)))
    private[CompileDraft] def section(text: Text): Option[Article.Patch.Section] =
      Option(raw(text).trim).filter(_.nonEmpty).map(named => Article.Patch.Section.lift.carried(carry(named)))
    private[CompileDraft] def title(text: Text): Option[Article.Title] =
      Option(text).map(raw(_).trim).filter(_.nonEmpty).map(named => Article.Title.lift.carried(carry(named)))
    private[CompileDraft] def summary(text: Text): Option[Article.Summary] =
      Option(text).map(raw(_).trim).filter(_.nonEmpty).map(said => Article.Summary.lift.carried(carry(said)))
    private[CompileDraft] def slugTitle(slug: Slug): Article.Title = Article.Title.lift.carried(carry(raw(slug)))
    private[CompileDraft] def index: Article.Kind.Word = Article.Kind.Word.lift.carried(carry("index"))
    private[CompileDraft] def blank(body: Article.Body): Boolean = raw(body).trim.isEmpty
    private[CompileDraft] def key(citekey: Citekey): String = raw(citekey)
    private[CompileDraft] def status(status: Source.Status): String = status.toString.toLowerCase(Locale.ROOT)
    private[CompileDraft] def text(value: String): Text = Text.lift.carried(carry(value))

    private[CompileDraft] def sectionless(section: Option[Article.Patch.Section]): String =
      s"the article has no heading '${section.fold("")(raw(_))}': name one it has, or none to append at the end"

    private[CompileDraft] def reason(answer: ReasonAnswer): (Option[Citekey], String) =
      val name = Option(answer.citekey).fold("")(raw(_)).trim.stripPrefix("[[").stripSuffix("]]").trim
      val citekey = Citekey.lift.parsed(carry(name.toLowerCase(Locale.ROOT))).toOption
      (citekey, Option(answer.reason).fold("")(raw(_)))

    private[CompileDraft] def short(reason: String): String = reason.trim.take(60)
    private[CompileDraft] def outside(citekey: Citekey): String =
      s"a reason for [[${raw(citekey)}]], which the filter does not return: give reasons only for sources of the claim table"
    private[CompileDraft] def reasonForCited(citekey: Citekey): String =
      s"a reason for [[${raw(citekey)}]], which the text cites: drop the reason"
    private[CompileDraft] def reasonless(citekey: Citekey): String = s"the reason for [[${raw(citekey)}]] is empty"
    private[CompileDraft] def rationale(reason: String, chars: ReviewPanel.Count): Article.Rationale =
      Article.Rationale.lift.carried(carry(reason.trim.replaceAll("\\s+", " ").take(ReviewPanel.Count.number(chars))))
    private[CompileDraft] def untabled(citekey: Citekey): String =
      s"[[${raw(citekey)}]] is cited but has no claim in the claim table: cite only the table's sources"
    private[CompileDraft] def unaccounted(citekey: Citekey): String =
      s"[[${raw(citekey)}]] has claims in the table but is neither cited nor given a reason in `reasons`"
    private[CompileDraft] def statusless(citekey: Citekey, status: Source.Status): String =
      s"the first paragraph citing [[${raw(citekey)}]] does not state its status (${this.status(status)})"
    private[CompileDraft] def findingText(finding: Ledger.Finding): String =
      s"${raw(finding.where)}: ${raw(finding.issue)} — ${raw(finding.fix)}"
    private[CompileDraft] def finding(finding: Ledger.Finding): String = findingText(finding)
    private[CompileDraft] def notUsed(citekey: Citekey, reason: Article.Rationale): Text =
      text(s"${raw(citekey)}: ${raw(reason)}")
    private[CompileDraft] def unexplained(citekey: Citekey): Text =
      text(s"${raw(citekey)}: claims extracted but neither cited nor given a reason")
    private[CompileDraft] def feedback(problems: Vector[String]): RunSteps.Feedback =
      RunSteps.Feedback.lift.carried(carry(problems.mkString("; ")))

    private[CompileDraft] def blocks(body: Article.Body): Vector[String] =
      raw(body).split("\\n\\s*\\n").toVector.map(_.trim).filter(_.nonEmpty)
