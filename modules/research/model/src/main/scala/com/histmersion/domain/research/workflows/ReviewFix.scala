package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunSteps
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.research.articles.review.Ledger
import domain.research.articles.{Article, Critique, Draft, Pairing}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec
import scala.math.{max, min}

object ReviewFix:
  final case class Rejection(
      id: ReviewPanel.Text,
      reason: ReviewPanel.Text,
      citekey: ReviewPanel.Text,
      quote: ReviewPanel.Text
  ) derives CanEqual

  final case class SetAside(id: ReviewPanel.Text, pair: Option[ReviewPanel.Text], reason: ReviewPanel.Text)
      derives CanEqual

  final case class WontFix(id: ReviewPanel.Text, reason: ReviewPanel.Text) derives CanEqual

  final case class Reason(citekey: ReviewPanel.Text, reason: ReviewPanel.Text) derives CanEqual

  final case class Answer(
      edits: Vector[Draft.Edit],
      applied: Vector[ReviewPanel.Text],
      rejected: Vector[Rejection],
      unresolvedMoved: Vector[ReviewPanel.Text],
      notes: ReviewPanel.Text,
      reasons: Vector[Reason],
      wontFix: Vector[WontFix],
      setAside: Vector[SetAside]
  ) derives CanEqual

  final case class Revision(
      checked: Draft.Checked,
      body: Article.Body,
      repairs: Vector[Pairing.Hit],
      pairs: Vector[Critique]
  )

  trait Revise:
    def revised(edits: Vector[Draft.Edit]): Either[Problems, Revision]

  final case class Regression(id: Ledger.Finding.Id, why: Ledger.Reason) derives CanEqual

  def turns(
      base: ReviewPanel.Count,
      merged: ReviewArticle.Merged,
      settings: ReviewArticle.Settings
  ): ReviewPanel.Count =
    val least = max(1, ReviewPanel.Count.number(base))
    val asking = merged.findings.count(finding =>
      finding.severity == Ledger.Severity.Major || finding.reviewer == Ledger.Reviewer.Rules ||
        finding.reviewer == Ledger.Reviewer.Skeptic
    )
    val grown = least + max(0, ReviewPanel.Count.number(settings.fixerTurnsPerFinding)) * asking
    Words.count(max(least, min(ReviewPanel.Count.number(settings.fixerTurnsCap), grown)))

  def regressions(
      ledger: Ledger,
      before: Revision.Side,
      after: Revision.Side,
      minRatio: ReviewPanel.MinRatio
  ): Vector[Regression] =
    ledger.entries.filter(_.status == Ledger.Status.Fixed).flatMap { entry =>
      val pair = entry.finding.pair
        .filter(pair => answered(before.pairs, pair) && !answered(after.pairs, pair))
        .map(pair => Regression(entry.finding.id, Words.pairOpenAgain(pair)))
      val quote = Words.quoteOf(entry.finding)
      val back = Option
        .when(
          quote.length >= 12 && ReviewPanel
            .found(quote = quote, body = Words.body(before.body), minRatio = minRatio)
            .isEmpty &&
            ReviewPanel.found(quote = quote, body = Words.body(after.body), minRatio = minRatio).nonEmpty
        )(Regression(entry.finding.id, Words.textBack(quote)))
      val lost = entry.closed.toVector
        .flatMap(closure => closure.quote.toVector.flatMap(Words.linked))
        .distinct
        .filter(citekey => cites(before.body, citekey) && !cites(after.body, citekey))
        .map(citekey => Regression(entry.finding.id, Words.uncitedNow(citekey)))
      (pair.toVector ++ back.toVector ++ lost).take(1)
    }

  object Revision:
    final case class Side(body: Article.Body, pairs: Vector[Critique])

  def checked(
      answer: Answer,
      merged: ReviewArticle.Merged,
      ledger: Ledger,
      snapshot: ReviewArticle.Snapshot,
      revise: Revise,
      rule: ReviewPanel.Rule,
      round: RunSteps.Round
  ): Either[RunSteps.Feedback, ReviewArticle.Fix] =
    val byId = merged.findings.map(finding => finding.id -> finding).toMap
    val applied0 = answer.applied.flatMap(Words.id).distinct
    val unknown = (applied0 ++ answer.rejected.flatMap(rejection => Words.id(rejection.id)))
      .filterNot(byId.contains)
      .distinct
      .map(Words.unknownFinding)
    val rejections = answer.rejected.map(rejected(_, byId, rule))
    val rejectedOk = rejections.collect { case Right(rejection) => rejection }
    val rejectedBad = rejections.collect { case Left(failed) => failed }
    val declined = answer.wontFix.map(declining(_, byId, snapshot))
    revise.revised(answer.edits) match
      case Left(_)      => Left(Words.feedback(Vector(Words.unchecked)))
      case Right(first) =>
        val before = Revision.Side(snapshot.body, snapshot.critiques)
        val (asides, pairsAside, asideProblems) =
          setAsides(answer.setAside, byId, snapshot.critiques ++ first.pairs, rule.reasonChars)
        val aside = asides.map(_.pair) ++ pairsAside.map(_.pair)
        def answeredAfter(pair: Ledger.Pair, revision: Revision): Boolean =
          aside.exists(held => ReviewPanel.same(one = held, other = pair)) ||
            Critique.find(revision.pairs, one = pair.src, other = pair.dst).forall(found => !ReviewPanel.bearing(found))
        def reopened(revision: Revision): Vector[Regression] =
          regressions(
            ledger,
            before = before,
            after = Revision.Side(revision.body, revision.pairs),
            minRatio = rule.minRatio
          )
        val revision =
          if round == RunSteps.Round.More || reopened(first).isEmpty then first
          else dropping(first, answer.edits, revise, reopened)
        val pairUnanswered = applied0
          .flatMap(byId.get)
          .filter(ReviewPanel.missingCritique)
          .flatMap(finding => finding.pair.filterNot(answeredAfter(_, revision)).map(finding.id -> _))
        val applied =
          if round == RunSteps.Round.Last then applied0.filterNot(id => pairUnanswered.exists(_._1 == id)) else applied0
        val brought = revision.pairs
          .filter(pair =>
            ReviewPanel.bearing(pair) &&
              Critique.find(snapshot.critiques, one = pair.src.citekey, other = pair.dst.citekey).isEmpty &&
              !aside.exists(held => ReviewPanel.same(one = held, other = Words.directed(pair)))
          )
        val repaired = merged.findings
          .filter(finding => ReviewPanel.missingCritique(finding) && !applied.contains(finding.id))
          .filter(finding =>
            finding.pair.exists(pair =>
              revision.repairs
                .exists(hit => ReviewPanel.same(one = Ledger.Pair(src = hit.cited, dst = hit.missing), other = pair)) &&
                answeredAfter(pair, revision)
            )
          )
          .map(_.id)
        val declinedOk = declined.collect { case Right(said) => said }
        val decided = applied.toSet ++ rejectedOk.map(_.id) ++ rejectedBad.map(_._1) ++ asides.map(_.id) ++ repaired
        val undecided = merged.majors
          .filterNot(finding =>
            decided(finding.id) || declinedOk.exists(_.id == finding.id) || pairUnanswered.exists(_._1 == finding.id)
          )
          .map(finding => Words.undecided(finding.id, needsFilter(finding, snapshot)))
        val (reasons, reasonProblems) = coverageReasons(answer.reasons, snapshot, revision.body, rule.reasonChars)
        val noEdit = Option.when(
          applied.nonEmpty && revision.checked.results.forall(_.issue.isDefined) && reasons.isEmpty &&
            asides.isEmpty && revision.repairs.isEmpty
        )(Words.noEdit(applied))
        val problems = revision.checked.issues.map(Words.issue) ++ reasonProblems ++ noEdit.toVector ++ unknown ++
          undecided ++ rejectedBad.map(_._2) ++ declined.collect { case Left(problem) => problem } ++ asideProblems ++
          pairUnanswered.map((id, pair) => Words.pairUnanswered(id, pair)) ++
          Option.when(brought.nonEmpty)(Words.brought(brought)).toVector ++
          reopened(revision).map(Words.regression)
        val fatal = revision.checked.fatal == Draft.Fatal.Fatal
        if problems.nonEmpty && (round == RunSteps.Round.More || fatal) then Left(Words.feedback(problems))
        else
          val wontFix = declinedOk.filterNot(said => applied.contains(said.id)).distinctBy(_.id)
          val setAside = asides.filterNot(said => applied.contains(said.id) || rejectedOk.exists(_.id == said.id))
          val answered = applied.toSet ++ rejectedOk.map(_.id) ++ wontFix.map(_.id) ++ setAside.map(_.id) ++ repaired
          val notFixed = merged.findings
            .filterNot(finding => answered(finding.id) || merged.deferred.contains(finding.id))
            .map(finding =>
              Ledger.Declined(
                finding.id,
                Words.notFixedWhy(
                  pairUnanswered.find(_._1 == finding.id).map(_._2),
                  rejectedBad.exists(_._1 == finding.id),
                  finding.severity
                )
              )
            )
          Right(
            ReviewArticle.Fix(
              body = revision.body,
              edits = revision.checked.results.map(Words.edit),
              applied = applied.filter(byId.contains),
              rejected = rejectedOk,
              unverified = rejectedBad.map(_._1).filter(byId.contains).distinct,
              unresolvedMoved = answer.unresolvedMoved.flatMap(Words.moved),
              notes = Words.notes(answer.notes),
              wordsBefore = Draft.Words.of(snapshot.body),
              wordsAfter = Draft.Words.of(revision.body),
              reasons = reasons,
              wontFix = wontFix,
              setAside = setAside,
              repaired = repaired,
              repairs = revision.repairs.map(Words.repair),
              notFixed = notFixed,
              pairsAside = pairsAside
            )
          )

  private def dropping(
      first: Revision,
      edits: Vector[Draft.Edit],
      revise: Revise,
      reopened: Revision -> Vector[Regression]
  ): Revision =
    @tailrec
    def loop(rest: List[Draft.Index], current: Revision): Revision = rest match
      case Nil                            => current
      case _ if reopened(current).isEmpty => current
      case index :: tail                  =>
        val keep = current.checked.results.filter(result => result.issue.isEmpty && result.index != index).map(_.edit)
        revise.revised(edits.filter(keep.contains)) match
          case Right(trial)
              if reopened(trial).size < reopened(current).size && trial.checked.fatal != Draft.Fatal.Fatal =>
            loop(tail, trial)
          case Right(_) | Left(_) => loop(tail, current)
    loop(first.checked.results.filter(_.issue.isEmpty).map(_.index).reverse.toList, first)

  private def rejected(
      said: Rejection,
      byId: Map[Ledger.Finding.Id, Ledger.Finding],
      rule: ReviewPanel.Rule
  ): Either[(Ledger.Finding.Id, ReviewPanel.Reason), Ledger.Rejection] =
    Words.id(said.id).fold(Left(Words.blankId -> Words.rejectionListed(said.id))) { id =>
      val refused = (reason: ReviewPanel.Reason) => Left(id -> reason)
      byId.get(id) match
        case None                                                            => refused(Words.rejectionListed(said.id))
        case Some(finding) if finding.reviewer == Ledger.Reviewer.Mechanical =>
          refused(Words.unrejectable(id, Words.mechanicalCheck))
        case Some(finding) if finding.reviewer == Ledger.Reviewer.ColdReader =>
          refused(Words.unrejectable(id, Words.readerConfusion))
        case Some(_) if Words.blank(said.reason) => refused(Words.rejectionReason(id))
        case Some(_)                             =>
          Words.citekey(said.citekey).flatMap(rule.records.record) match
            case None         => refused(Words.rejectionCitekey(id, said.citekey))
            case Some(record) =>
              ReviewPanel.recorded(said.quote, record, rule.minRatio) match
                case None        => refused(Words.rejectionQuote(id, record.citekey))
                case Some(ratio) =>
                  Right(
                    Ledger.Rejection(
                      id = id,
                      reason = Words.reason(said.reason),
                      citekey = record.citekey,
                      quote = Words.closureQuote(said.quote),
                      ratio = ratio
                    )
                  )
    }

  private def declining(
      said: WontFix,
      byId: Map[Ledger.Finding.Id, Ledger.Finding],
      snapshot: ReviewArticle.Snapshot
  ): Either[ReviewPanel.Reason, Ledger.Declined] =
    Words.id(said.id) match
      case None     => Left(Words.wontFixId)
      case Some(id) =>
        byId.get(id) match
          case None => Left(Words.noSuchFinding(id))
          case Some(finding) if finding.severity == Ledger.Severity.Major && !needsFilter(finding, snapshot) =>
            Left(Words.onlyMinorDeclined(id))
          case Some(_) if Words.blank(said.reason) => Left(Words.giveReason(id))
          case Some(_)                             => Right(Ledger.Declined(id, Words.reason(said.reason)))

  private def needsFilter(finding: Ledger.Finding, snapshot: ReviewArticle.Snapshot): Boolean =
    finding.severity == Ledger.Severity.Major && snapshot.coverage.isEmpty && Words.coverage(finding)

  private def setAsides(
      said: Vector[SetAside],
      byId: Map[Ledger.Finding.Id, Ledger.Finding],
      pairs: Vector[Critique],
      reasonChars: ReviewPanel.Count
  ): (Vector[Ledger.SetAside], Vector[ReviewArticle.Aside], Vector[ReviewPanel.Reason]) =
    def held(named: Ledger.Pair, reason: String): Either[ReviewPanel.Reason, Ledger.Pair] =
      Critique.find(pairs, one = named.src, other = named.dst) match
        case None                                                             => Left(Words.notOnChecklist(named))
        case Some(_) if reason.isEmpty                                        => Left(Words.reasonMissing(named))
        case Some(_) if reason.length > ReviewPanel.Count.number(reasonChars) =>
          Left(Words.reasonLong(named, reason.length))
        case Some(found) => Right(Words.directed(found))
    val results: Vector[Either[ReviewPanel.Reason, Either[Ledger.SetAside, ReviewArticle.Aside]]] = said.map { aside =>
      val reason = Words.collapsed(aside.reason)
      val named = aside.pair.flatMap(ReviewPanel.pairOf)
      Words.id(aside.id) match
        case None =>
          named
            .toRight(Words.setAsideNamed)
            .flatMap(held(_, reason))
            .map(pair => Right(ReviewArticle.Aside(pair, Words.rationale(reason), None)))
        case Some(id) =>
          byId.get(id) match
            case None                                                   => Left(Words.noSuchFinding(id))
            case Some(finding) if !ReviewPanel.missingCritique(finding) => Left(Words.missingCritiqueOnly(id))
            case Some(finding)                                          =>
              named
                .orElse(finding.pair)
                .toRight(Words.findingPair(id))
                .flatMap(held(_, reason))
                .map(pair => Left(Ledger.SetAside(id, pair, Words.reasonText(reason))))
    }
    val ok = results.collect { case Right(made) => made }
    (
      ok.collect { case Left(aside) => aside }.distinctBy(_.id),
      ok.collect { case Right(aside) => aside }.distinctBy(aside => (aside.pair.src, aside.pair.dst)),
      results.collect { case Left(problem) => problem }
    )

  private def coverageReasons(
      said: Vector[Reason],
      snapshot: ReviewArticle.Snapshot,
      body: Article.Body,
      reasonChars: ReviewPanel.Count
  ): (Vector[ReviewArticle.Fix.Reason], Vector[ReviewPanel.Reason]) =
    snapshot.coverage match
      case None           => (Vector.empty, Option.when(said.nonEmpty)(Words.reasonsUnfiltered).toVector)
      case Some(filtered) =>
        val citedAfter = body.withoutNotUsed.targets.flatMap(_.citekey).toSet
        val inFilter = (filtered.notUsed.map(_.source.citekey) ++ filtered.cited.map(_.citekey)).toSet
        val stored = filtered.reasons.flatMap(reason => reason.target.citekey).toSet
        val checked = said.map { reason =>
          Words.citekey(reason.citekey) match
            case None          => Left(Words.reasonCitekey(reason.citekey))
            case Some(citekey) =>
              val text = Words.collapsed(reason.reason)
              if text.isEmpty && stored(citekey) then Right(ReviewArticle.Fix.Reason(citekey, Words.rationale(text)))
              else if text.isEmpty then Left(Words.storedReason(citekey))
              else if !inFilter(citekey) then Left(Words.filterReturns(citekey))
              else if citedAfter(citekey) then Left(Words.leftOut(citekey))
              else if text.length > ReviewPanel.Count.number(reasonChars) then Left(Words.reasonTooLong(citekey))
              else Right(ReviewArticle.Fix.Reason(citekey, Words.rationale(text)))
        }
        (checked.collect { case Right(reason) => reason }, checked.collect { case Left(problem) => problem })

  private def answered(pairs: Vector[Critique], pair: Ledger.Pair): Boolean =
    Critique.find(pairs, one = pair.src, other = pair.dst).exists(_.state != Critique.State.Open)

  private def cites(body: Article.Body, citekey: Citekey): Boolean =
    body.targets.flatMap(_.citekey).contains(citekey)

  private object Number extends Newtype[Int, Pure]:
    private[ReviewFix] def of(number: Int): T = carry(number)

  private object Words extends Newtype[String, Pure]:
    private def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    private def reasonOf(text: String): ReviewPanel.Reason = ReviewPanel.Reason.lift.carried(carry(text))

    private[ReviewFix] def count(number: Int): ReviewPanel.Count = ReviewPanel.Count.lift.carried(Number.of(number))
    private[ReviewFix] def body(body: Article.Body): String = raw(body)
    private[ReviewFix] def quoteOf(finding: Ledger.Finding): String = raw(finding.quote).trim
    private[ReviewFix] def blank(text: ReviewPanel.Text): Boolean = raw(text).trim.isEmpty
    private[ReviewFix] def collapsed(text: ReviewPanel.Text): String = raw(text).trim.replaceAll("\\s+", " ")
    private[ReviewFix] def coverage(finding: Ledger.Finding): Boolean =
      raw(finding.kind).trim.equalsIgnoreCase("coverage")

    private[ReviewFix] def id(text: ReviewPanel.Text): Option[Ledger.Finding.Id] =
      Option(raw(text).trim).filter(_.nonEmpty).map(trimmed => Ledger.Finding.Id.lift.carried(carry(trimmed)))
    private[ReviewFix] def blankId: Ledger.Finding.Id = Ledger.Finding.Id.lift.carried(carry(""))
    private[ReviewFix] def citekey(text: ReviewPanel.Text): Option[Citekey] =
      Citekey.lift.parsed(carry(raw(text).trim.stripPrefix("[[").stripSuffix("]]").trim)).toOption
    private[ReviewFix] def linked(quote: Ledger.Closure.Quote): Vector[Citekey] =
      "\\[\\[([^\\]|]+)".r
        .findAllMatchIn(raw(quote))
        .flatMap(found => Option(found.group(1)))
        .toVector
        .flatMap(name => Citekey.lift.parsed(carry(name.trim)).toOption)
    private[ReviewFix] def directed(pair: Critique): Ledger.Pair =
      Ledger.Pair(src = pair.src.citekey, dst = pair.dst.citekey)

    private[ReviewFix] def reason(text: ReviewPanel.Text): Ledger.Reason =
      Ledger.Reason.lift.carried(carry(raw(text).trim))
    private[ReviewFix] def reasonText(text: String): Ledger.Reason = Ledger.Reason.lift.carried(carry(text))
    private[ReviewFix] def rationale(text: String): Article.Rationale = Article.Rationale.lift.carried(carry(text))
    private[ReviewFix] def closureQuote(text: ReviewPanel.Text): Ledger.Closure.Quote =
      Ledger.Closure.Quote.lift.carried(carry(raw(text).trim))
    private[ReviewFix] def notes(text: ReviewPanel.Text): ReviewArticle.Fix.Notes =
      ReviewArticle.Fix.Notes.lift.carried(carry(raw(text).trim))
    private[ReviewFix] def moved(text: ReviewPanel.Text): Option[ReviewArticle.Fix.Moved] =
      Option(raw(text).trim).filter(_.nonEmpty).map(trimmed => ReviewArticle.Fix.Moved.lift.carried(carry(trimmed)))

    private[ReviewFix] def edit(result: Draft.Result): ReviewArticle.Fix.Edit =
      ReviewArticle.Fix.Edit(
        index = result.index,
        op = result.edit.op,
        anchor = result.edit.anchor,
        text = result.edit.text.getOrElse(Draft.Passage.none),
        skipped = result.issue.map(issue => ReviewArticle.Fix.Skipped.lift.carried(carry(flaw(issue))))
      )

    private[ReviewFix] def repair(hit: Pairing.Hit): ReviewArticle.Fix.Repair =
      ReviewArticle.Fix.Repair.lift.carried(
        carry(
          s"${raw(hit.where)}: [[${raw(hit.missing)}]] cited beside [[${raw(hit.cited)}]] (named ${raw(hit.named)})"
        )
      )

    private def flaw(issue: Draft.Issue): String = issue.flaw match
      case Draft.Flaw.Unanchored           => "the anchor is not in the body"
      case Draft.Flaw.Ambiguous(anchor, _) => s"the anchor \"${raw(anchor)}\" occurs more than once"
      case Draft.Flaw.Required(_)          => "the edit lacks its anchor or text"
      case Draft.Flaw.Textless             => "a replacement needs text"
      case Draft.Flaw.Escaped              => "escaped link brackets render as text and link nothing"
      case Draft.Flaw.Dangling(target)     => s"[[${raw(target)}]] is neither a citekey nor an article"
      case Draft.Flaw.SourcesCited         => "a hand-written Sources cited section: code generates it"
      case Draft.Flaw.NotUsed              => "a hand-written Not used section: code generates it"
      case Draft.Flaw.Method               => "a hand-written Method note: code generates it"
      case Draft.Flaw.Uncited(opening)     => s"a paragraph still cites no source: \"${raw(opening)}\""
      case Draft.Flaw.Filler(found)        => s"banned filler: ${found.map(raw(_)).mkString(", ")}"
      case Draft.Flaw.Formatted(_)         => "a formatting error the edits introduced"
      case Draft.Flaw.Empty                => "the body is empty"

    private[ReviewFix] def issue(issue: Draft.Issue): ReviewPanel.Reason =
      val place = issue.places.collectFirst { case Draft.Place.Edited(index, _, head) =>
        s"edit ${Index.text(index)} (\"${raw(head)}\")"
      }
      reasonOf(place.fold(flaw(issue))(at => s"$at: ${flaw(issue)}"))

    private object Index extends Newtype[Int, Pure]:
      private[Words] def text(index: Draft.Index): String = unwrap(lift.carried(index)).toString

    private[ReviewFix] def feedback(reasons: Vector[ReviewPanel.Reason]): RunSteps.Feedback =
      RunSteps.Feedback.lift.carried(carry(reasons.map(raw(_)).mkString("; ")))

    private[ReviewFix] def unchecked: ReviewPanel.Reason = reasonOf("the revision could not be checked; answer again")
    private[ReviewFix] def unknownFinding(id: Ledger.Finding.Id): ReviewPanel.Reason =
      reasonOf(s"${raw(id)} is not an open finding of this pass")
    private[ReviewFix] def rejectionListed(id: ReviewPanel.Text): ReviewPanel.Reason =
      reasonOf(s"rejection of '${raw(id)}': reject only a finding the list shows")
    private[ReviewFix] def mechanicalCheck: String = "a mechanical check is certain"
    private[ReviewFix] def readerConfusion: String = "a reader's confusion is a fact"
    private[ReviewFix] def unrejectable(id: Ledger.Finding.Id, why: String): ReviewPanel.Reason =
      reasonOf(s"${raw(id)} cannot be rejected: $why; fix it")
    private[ReviewFix] def rejectionReason(id: Ledger.Finding.Id): ReviewPanel.Reason =
      reasonOf(s"rejection of ${raw(id)}: give the reason")
    private[ReviewFix] def rejectionCitekey(id: Ledger.Finding.Id, said: ReviewPanel.Text): ReviewPanel.Reason =
      reasonOf(s"rejection of ${raw(id)}: [[${raw(said).trim}]] is not a citekey of the corpus")
    private[ReviewFix] def rejectionQuote(id: Ledger.Finding.Id, citekey: Citekey): ReviewPanel.Reason =
      reasonOf(
        s"rejection of ${raw(id)}: its quote is not in the record of [[${raw(citekey)}]] — a rejection you cannot quote is not a rejection"
      )
    private[ReviewFix] def wontFixId: ReviewPanel.Reason = reasonOf("give each declined finding its id")
    private[ReviewFix] def noSuchFinding(id: Ledger.Finding.Id): ReviewPanel.Reason =
      reasonOf(s"'${raw(id)}' is no finding of this pass")
    private[ReviewFix] def onlyMinorDeclined(id: Ledger.Finding.Id): ReviewPanel.Reason =
      reasonOf(s"${raw(id)} is MAJOR: apply or reject it; only a MINOR may be declined")
    private[ReviewFix] def giveReason(id: Ledger.Finding.Id): ReviewPanel.Reason =
      reasonOf(s"${raw(id)}: give the reason")
    private[ReviewFix] def undecided(id: Ledger.Finding.Id, filterless: Boolean): ReviewPanel.Reason =
      reasonOf(
        if filterless then s"${raw(id)} is MAJOR: decline it in wontFix (the article records no filter)"
        else s"${raw(id)} is MAJOR: apply it with an edit or reject it with the record's sentence"
      )
    private[ReviewFix] def noEdit(applied: Vector[Ledger.Finding.Id]): ReviewPanel.Reason =
      reasonOf(s"${applied.map(raw(_)).mkString(", ")} listed as applied, but no edit applied")
    private[ReviewFix] def pairUnanswered(id: Ledger.Finding.Id, pair: Ledger.Pair): ReviewPanel.Reason =
      reasonOf(
        s"${raw(id)} is listed as applied, but [[${raw(pair.src)}]] and [[${raw(pair.dst)}]] are not cited in one paragraph: cite both in the paragraph that makes the claim, or set the pair aside with a reason"
      )
    private[ReviewFix] def brought(pairs: Vector[Critique]): ReviewPanel.Reason =
      reasonOf(
        s"the revision cites works whose recorded critiques it discusses nowhere: ${pairs.map(pair => s"${raw(pair.src.citekey)}>${raw(pair.dst.citekey)}").mkString(", ")} — cite the critic beside each, or set the pair aside with no finding id"
      )
    private[ReviewFix] def regression(found: Regression): ReviewPanel.Reason =
      reasonOf(s"the revision reopens ${raw(found.id)}: ${raw(found.why)}")
    private[ReviewFix] def pairOpenAgain(pair: Ledger.Pair): Ledger.Reason =
      Ledger.Reason.lift.carried(
        carry(
          s"[[${raw(pair.src)}]] and [[${raw(pair.dst)}]] are no longer cited in one paragraph — the critique it answered is open again"
        )
      )
    private[ReviewFix] def textBack(quote: String): Ledger.Reason =
      Ledger.Reason.lift.carried(carry(s"the text it fixed is back: \"${quote.take(100)}\""))
    private[ReviewFix] def uncitedNow(citekey: Citekey): Ledger.Reason =
      Ledger.Reason.lift.carried(carry(s"[[${raw(citekey)}]], which its fix cites, is cited nowhere any more"))
    private[ReviewFix] def notOnChecklist(pair: Ledger.Pair): ReviewPanel.Reason =
      reasonOf(s"set aside ${raw(pair.src)}>${raw(pair.dst)}: set aside only a pair of the critique checklist")
    private[ReviewFix] def reasonMissing(pair: Ledger.Pair): ReviewPanel.Reason =
      reasonOf(s"set aside ${raw(pair.src)}>${raw(pair.dst)}: give the reason")
    private[ReviewFix] def reasonLong(pair: Ledger.Pair, length: Int): ReviewPanel.Reason =
      reasonOf(s"set aside ${raw(pair.src)}>${raw(pair.dst)}: the reason has $length characters; shorten it")
    private[ReviewFix] def setAsideNamed: ReviewPanel.Reason =
      reasonOf("a set-aside with no finding id names its pair, as src>dst")
    private[ReviewFix] def missingCritiqueOnly(id: Ledger.Finding.Id): ReviewPanel.Reason =
      reasonOf(s"set aside ${raw(id)}: only a missing-critique finding is set aside")
    private[ReviewFix] def findingPair(id: Ledger.Finding.Id): ReviewPanel.Reason =
      reasonOf(s"set aside ${raw(id)}: name the pair, as src>dst")
    private[ReviewFix] def reasonsUnfiltered: ReviewPanel.Reason =
      reasonOf("the article records no filter: give no `reasons`")
    private[ReviewFix] def reasonCitekey(said: ReviewPanel.Text): ReviewPanel.Reason =
      reasonOf(s"reason for [[${raw(said).trim}]]: not a citekey")
    private[ReviewFix] def storedReason(citekey: Citekey): ReviewPanel.Reason =
      reasonOf(s"reason for [[${raw(citekey)}]]: an empty reason removes a stored one, and none is stored")
    private[ReviewFix] def filterReturns(citekey: Citekey): ReviewPanel.Reason =
      reasonOf(s"reason for [[${raw(citekey)}]]: give reasons only for sources the filter returns")
    private[ReviewFix] def leftOut(citekey: Citekey): ReviewPanel.Reason =
      reasonOf(
        s"reason for [[${raw(citekey)}]]: the revised article cites it; give reasons only for sources it leaves out"
      )
    private[ReviewFix] def reasonTooLong(citekey: Citekey): ReviewPanel.Reason =
      reasonOf(s"reason for [[${raw(citekey)}]]: shorten the reason")
    private[ReviewFix] def notFixedWhy(
        unanswered: Option[Ledger.Pair],
        unverified: Boolean,
        severity: Ledger.Severity
    ): Ledger.Reason =
      val why = unanswered
        .map(pair =>
          s"listed as applied, but [[${raw(pair.src)}]] and [[${raw(pair.dst)}]] are not cited in one paragraph"
        )
        .orElse(Option.when(unverified)("its rejection's quote is not in the record it names"))
        .getOrElse(
          if severity == Ledger.Severity.Major then "the fixer neither applied nor rejected it"
          else "the fixer did not answer it"
        )
      Ledger.Reason.lift.carried(carry(why))
