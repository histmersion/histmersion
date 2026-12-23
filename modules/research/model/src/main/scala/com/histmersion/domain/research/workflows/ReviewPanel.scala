package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunSteps
import domain.automation.approvals.ApprovalService
import domain.automation.subjects.{Approval, OpenWork, Subject}
import domain.library.Citekey
import domain.library.formatting.Format
import domain.library.sources.Source
import domain.research.articles.{Article, Coverage, Critique, Draft}
import domain.research.articles.review.Ledger
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.text.Normalizer
import java.util.Locale
import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.math.{abs, ceil, max, min}
import scala.util.matching.Regex

object ReviewPanel:
  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[workflows] def number(count: Count): Int = unwrap(count)

  type MinRatio = MinRatio.T
  object MinRatio extends Newtype[Double, Pure]:
    private[workflows] def share(ratio: MinRatio): Double = unwrap(ratio)

  final case class Evidence(citekey: Text, offset: Option[Count], quote: Text) derives CanEqual

  final case class Finding(
      severity: Text,
      kind: Text,
      where: Text,
      quote: Text,
      problem: Text,
      fix: Text,
      evidence: Vector[Evidence],
      pair: Option[Text]
  ) derives CanEqual

  final case class ReaderFinding(severity: Text, kind: Text, where: Text, quote: Text, problem: Text, fix: Text)
      derives CanEqual

  final case class Check(id: Text, fixed: Ledger.Check.Fixed, quote: Text, note: Text) derives CanEqual

  final case class SpotCheck(citekey: Text, claim: Text, verdict: Text, recordQuote: Text) derives CanEqual

  final case class NotMaterial(pair: Text, reason: Text) derives CanEqual

  final case class Proposal(
      kind: Text,
      citekey: Text,
      status: Option[Text],
      edgeKind: Option[Text],
      target: Option[Text],
      evidence: Text,
      quote: Text
  ) derives CanEqual

  final case class Rules(
      verdict: Text,
      findings: Vector[Finding],
      filter: Text,
      uncitedRelevant: Vector[Text],
      statusesSilent: Vector[Text],
      spotChecks: Vector[SpotCheck],
      checks: Vector[Check]
  ) derives CanEqual

  final case class ColdReader(
      verdict: Text,
      explainBack: Text,
      emptySlots: Vector[Text],
      findings: Vector[ReaderFinding],
      termsUndefined: Count,
      opaqueSentences: Count,
      lostAt: Option[Text],
      checks: Vector[Check]
  ) derives CanEqual

  final case class Skeptic(
      verdict: Text,
      findings: Vector[Finding],
      proposals: Vector[Proposal],
      claimsChecked: Count,
      checks: Vector[Check],
      notMaterial: Vector[NotMaterial]
  ) derives CanEqual

  final case class Recheck(checks: Vector[Check], findings: Vector[Finding], lessons: Vector[Text]) derives CanEqual

  final case class Record(citekey: Citekey, text: Text)

  trait Records:
    def record(citekey: Citekey): Option[Record]

  enum Full derives CanEqual:
    case Full, Short

  final case class Rule(records: Records, minRatio: MinRatio, reasonChars: Count)

  final case class Prior(asked: Vector[Ledger.Finding], body: Article.Body)

  final case class Critiques(pairs: Vector[Critique], shown: Vector[Critique], full: Full)

  final case class Spots(required: Count, cited: Vector[Citekey])

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]

  enum Sections derives CanEqual:
    case Generated, Given

  def spotsRequired(least: Count, inCorpus: Vector[Citekey]): Count =
    Words.count(max(0, min(Count.number(least), inCorpus.distinct.size)))

  def unverified(reports: Vector[ReviewArticle.Report], spots: Spots): Option[ReviewArticle.Line] =
    reports
      .find(_.reviewer == Ledger.Reviewer.Rules)
      .map(_.spotChecks.map(_.citekey).distinct.size)
      .filter(_ < Count.number(spots.required))
      .map(sources => Words.unverified(sources = sources, required = Count.number(spots.required)))

  def rules(
      answer: Rules,
      round: RunSteps.Round,
      prior: Prior,
      spots: Spots,
      critiques: Critiques,
      rule: Rule
  ): Either[RunSteps.Feedback, ReviewArticle.Report] =
    val (stated, refused) = findings(Ledger.Reviewer.Rules, answer.findings, rule)
    val (calibrated, _) = ReviewPanel.calibrated(
      stated,
      critiques.modify(_.shown).setTo(Vector.empty).modify(_.full).setTo(Full.Short),
      Vector.empty,
      round,
      prior.body,
      rule.minRatio
    )
    val (checks, unchecked) = checked(prior, answer.checks, round, rule.minRatio)
    val (spotted, unspotted) = spotChecks(answer.spotChecks, spots, prior.body, rule, round)
    val verdict = verdictOf(answer.verdict, stated, round).map(_ => ReviewArticle.Verdict.of(calibrated))
    settled(refused ++ unchecked ++ unspotted, verdict, calibrated, round)(verdict =>
      ReviewArticle.Report(
        reviewer = Ledger.Reviewer.Rules,
        verdict = verdict,
        findings = calibrated,
        explainBack = None,
        emptySlots = Vector.empty,
        proposals = Vector.empty,
        checks = checks,
        spotChecks = spotted,
        notMaterial = Vector.empty
      )
    )

  def coldReader(
      answer: ColdReader,
      round: RunSteps.Round,
      prior: Prior,
      rule: Rule
  ): Either[RunSteps.Feedback, ReviewArticle.Report] =
    val asFindings = answer.findings.map(finding =>
      Finding(
        severity = finding.severity,
        kind = finding.kind,
        where = finding.where,
        quote = finding.quote,
        problem = finding.problem,
        fix = finding.fix,
        evidence = Vector.empty,
        pair = None
      )
    )
    val (stated, refused) = findings(Ledger.Reviewer.ColdReader, asFindings, rule)
    val (slots, odd) = Words.slots(answer.emptySlots)
    val explained = Words.stated(answer.explainBack).map(Words.to[ReviewArticle.ExplainBack])
    val terms = Count.number(answer.termsUndefined)
    val over = terms > Words.termThreshold
    val added = (slots.map(Words.emptySlot) ++ Option.when(over)(Words.termCount(terms)).toVector).zipWithIndex
      .map((unnumbered, index) =>
        unnumbered.numbered(Words.findingId(Ledger.Reviewer.ColdReader, stated.size + index + 1))
      )
    val all = stated ++ added
    val (checks, unchecked) = checked(prior, answer.checks, round, rule.minRatio)
    val reasons =
      refused ++ odd.map(Words.slotUnknown) ++ explained.fold(Vector(Words.explainBack))(_ => Vector.empty) ++ unchecked
    val countOnly = over && Words.verdict(answer.verdict).contains(ReviewArticle.Verdict.Major)
    val verdict = verdictOf(answer.verdict, all, if countOnly then RunSteps.Round.Last else round)
    settled(reasons, verdict, all, round)(verdict =>
      ReviewArticle.Report(
        reviewer = Ledger.Reviewer.ColdReader,
        verdict = verdict,
        findings = all,
        explainBack = explained,
        emptySlots = slots.map(Words.to[ReviewArticle.Slot]),
        proposals = Vector.empty,
        checks = checks,
        spotChecks = Vector.empty,
        notMaterial = Vector.empty
      )
    )

  def skeptic(
      answer: Skeptic,
      round: RunSteps.Round,
      prior: Prior,
      critiques: Critiques,
      rule: Rule
  ): Either[RunSteps.Feedback, ReviewArticle.Report] =
    val (stated, refused) = findings(Ledger.Reviewer.Skeptic, answer.findings, rule)
    val proposed = answer.proposals.flatMap(proposal(_, rule))
    val (calibrated, sentBack) =
      ReviewPanel.calibrated(stated, critiques, proposed, round, prior.body, rule.minRatio)
    val (asides, unruled) = notMaterial(answer.notMaterial, calibrated, critiques, round, rule.reasonChars)
    val (checks, unchecked) = checked(prior, answer.checks, round, rule.minRatio)
    val verdict = verdictOf(answer.verdict, stated, round).map(_ => ReviewArticle.Verdict.of(calibrated))
    settled(refused ++ unchecked ++ sentBack ++ unruled, verdict, calibrated, round)(verdict =>
      ReviewArticle.Report(
        reviewer = Ledger.Reviewer.Skeptic,
        verdict = verdict,
        findings = calibrated,
        explainBack = None,
        emptySlots = Vector.empty,
        proposals = proposed,
        checks = checks,
        spotChecks = Vector.empty,
        notMaterial = asides
      )
    )

  def recheck(
      reviewer: Ledger.Reviewer,
      answer: Recheck,
      round: RunSteps.Round,
      prior: Prior,
      edited: Article.Body,
      pairs: Vector[Critique],
      rule: Rule
  ): Either[RunSteps.Feedback, Ledger.Recheck] =
    val (checks, unchecked) = checked(prior, answer.checks, round, rule.minRatio)
    val evidenced =
      if reviewer == Ledger.Reviewer.ColdReader then answer.findings.map(_.modify(_.evidence).setTo(Vector.empty))
      else answer.findings
    val (raw, refused) = findings(reviewer, evidenced, rule)
    val (calibrated, _) = ReviewPanel.calibrated(
      raw,
      Critiques(pairs = pairs, shown = Vector.empty, full = Full.Short),
      Vector.empty,
      round,
      prior.body,
      rule.minRatio
    )
    val reasons = unchecked ++ refused
    if reasons.nonEmpty && round == RunSteps.Round.More then Left(Words.feedback(reasons))
    else
      Right(
        Ledger.Recheck(
          reviewer = reviewer,
          checks = checks,
          findings = calibrated.map(scoped(_, edited, rule.minRatio)),
          lessons = Words.lessons(answer.lessons)
        )
      )

  def scoped(finding: Ledger.Finding, edited: Article.Body, minRatio: MinRatio): Ledger.Finding =
    val inside = Words.quoted(finding.quote).nonEmpty &&
      found(quote = Words.quoted(finding.quote), body = Words.body(edited), minRatio = minRatio).nonEmpty
    val factual = Words.factual(finding.kind) && finding.evidence.nonEmpty
    if finding.severity != Ledger.Severity.Major || inside || factual then finding
    else finding.modify(_.severity).setTo(Ledger.Severity.Minor)

  def onePerPair(found: Vector[Ledger.Finding], heldBySkeptic: Vector[Ledger.Pair]): Vector[Ledger.Finding] =
    val withPair = found.filter(finding => missingCritique(finding) && finding.pair.isDefined)
    found.zipWithIndex
      .filter { (finding, index) =>
        finding.pair.filter(_ => missingCritique(finding)) match
          case None       => true
          case Some(pair) =>
            val rivals = withPair.filter(other => other.pair.exists(named => same(one = named, other = pair)))
            val first = rivals.find(_.reviewer == Ledger.Reviewer.Skeptic).orElse(rivals.headOption)
            val firstIndex = first.map(chosen => found.indexWhere(_ eq chosen)).getOrElse(index)
            val held = finding.reviewer != Ledger.Reviewer.Skeptic &&
              heldBySkeptic.exists(named => same(one = named, other = pair))
            firstIndex == index && !held
      }
      .map(_._1)

  def heldPairs(
      checks: Vector[Ledger.Check],
      asked: Vector[Ledger.Finding],
      pairs: Vector[Critique]
  ): Vector[Ledger.Check] =
    checks.map { check =>
      asked
        .find(_.id == check.id)
        .flatMap(_.pair)
        .flatMap(pair => Critique.find(pairs, one = pair.src, other = pair.dst)) match
        case Some(open) if check.fixed == Ledger.Check.Fixed.Fixed && bearing(open) =>
          check
            .modify(_.fixed)
            .setTo(Ledger.Check.Fixed.Unfixed)
            .modify(_.note)
            .setTo(Words.heldNote(open, check.note))
        case _ => check
    }

  def pass(
      mechanical: Vector[Ledger.Finding],
      reports: Vector[ReviewArticle.Report],
      ledger: Ledger,
      pairs: Vector[Critique]
  ): Ledger.Pass =
    val merged = deduplicated(mechanical ++ reports.sortBy(_.reviewer.ordinal).flatMap(_.findings))
    val skeptics = ledger.open.filter(_.finding.reviewer == Ledger.Reviewer.Skeptic).flatMap(_.finding.pair)
    val asked = ledger.entries.map(_.finding)
    Ledger.Pass(
      mechanical = merged.filter(_.reviewer == Ledger.Reviewer.Mechanical),
      checks = reports.map(report => Ledger.Checked(report.reviewer, heldPairs(report.checks, asked, pairs))),
      cold = reports.find(_.reviewer == Ledger.Reviewer.ColdReader).map(_.findings),
      findings = onePerPair(merged.filterNot(_.reviewer == Ledger.Reviewer.Mechanical), skeptics)
    )

  def targeted(
      rechecks: Vector[Ledger.Recheck],
      ledger: Ledger,
      pairs: Vector[Critique]
  ): Vector[Ledger.Recheck] =
    val asked = ledger.entries.map(_.finding)
    rechecks.map(recheck => recheck.modify(_.checks).setTo(heldPairs(recheck.checks, asked, pairs)))

  def mechanical(
      kind: Article.Kind.Word,
      body: Article.Body,
      sections: Sections,
      issues: Vector[Draft.Issue],
      introduced: Vector[Format.Issue],
      drift: Vector[ReviewArticle.Snapshot.Filtered]
  ): Vector[Ledger.Finding] =
    val made = Words.mechanical(kind, body, sections, issues) ++ drift.flatMap(Words.drift) ++
      introduced.map(Words.introduced)
    made.zipWithIndex.map((unnumbered, index) =>
      unnumbered.numbered(Words.findingId(Ledger.Reviewer.Mechanical, index + 1))
    )

  def pairOf(text: Text): Option[Ledger.Pair] = Words.pair(Words.raw(text))

  private[workflows] def regression(
      finding: Ledger.Finding,
      start: Vector[Critique],
      now: Vector[Critique],
      edited: Article.Body,
      minRatio: MinRatio
  ): Boolean =
    val pairBack = missingCritique(finding) && finding.pair.exists(pair =>
      Critique.find(start, one = pair.src, other = pair.dst).exists(_.state != Critique.State.Open) &&
        Critique.find(now, one = pair.src, other = pair.dst).forall(_.state == Critique.State.Open)
    )
    val quote = Words.quoted(finding.quote)
    val wrote = (Words.factual(finding.kind) || Words.kindIs(finding.kind, "synth")) && quote.nonEmpty &&
      Words.body(edited).trim.nonEmpty &&
      found(quote = quote, body = Words.body(edited), minRatio = minRatio).nonEmpty
    pairBack || wrote

  private[workflows] def missingCritique(finding: Ledger.Finding): Boolean =
    Words.kindIs(finding.kind, "missing-critique")

  private[workflows] def bearing(pair: Critique): Boolean =
    pair.state == Critique.State.Open && pair.criticised.citing == Critique.Citing.Cited

  private[workflows] def same(one: Ledger.Pair, other: Ledger.Pair): Boolean =
    (one.src == other.src && one.dst == other.dst) || (one.src == other.dst && one.dst == other.src)

  private[workflows] def found(quote: String, body: String, minRatio: MinRatio): Option[Ledger.Evidence.Ratio] =
    Words.matched(quote = quote, body = body, least = MinRatio.share(minRatio)).map(Share.ratio)

  private[workflows] def quoted(quote: Text, body: Article.Body, minRatio: MinRatio): Option[Ledger.Evidence.Ratio] =
    found(quote = Words.raw(quote), body = Words.body(body), minRatio = minRatio)

  private[workflows] def recorded(quote: Text, record: Record, minRatio: MinRatio): Option[Ledger.Evidence.Ratio] =
    found(quote = Words.raw(quote), body = Words.raw(record.text), minRatio = minRatio)

  private def findings(
      reviewer: Ledger.Reviewer,
      answers: Vector[Finding],
      rule: Rule
  ): (Vector[Ledger.Finding], Vector[Reason]) =
    val checked = answers.zipWithIndex.map { (answer, index) =>
      val label = Words.At(s"finding ${index + 1} (${Words.raw(answer.problem).take(60)})")
      Words.severity(answer.severity) match
        case None => Left(Words.refused(label, Words.severityUnknown(answer.severity)))
        case Some(_) if Words.stated(answer.problem).isEmpty => Left(Words.refused(label, "state the problem"))
        case Some(_) if Words.stated(answer.where).isEmpty   => Left(Words.refused(label, "say where it is"))
        case Some(severity)                                  => Right(severity -> answer)
    }
    val built = checked.collect { case Right(found) => found }.zipWithIndex.map { case ((severity, answer), index) =>
      Ledger.Finding(
        id = Words.findingId(reviewer, index + 1),
        reviewer = reviewer,
        severity = severity,
        kind = Words.trimmed[Ledger.Finding.Kind](answer.kind),
        where = Words.trimmed[Ledger.Finding.Where](answer.where),
        quote = Words.trimmed[Ledger.Finding.Quote](answer.quote),
        issue = Words.trimmed[Ledger.Finding.Issue](answer.problem),
        fix = Words.trimmed[Ledger.Finding.Fix](answer.fix),
        evidence = answer.evidence.take(Words.maxEvidence).flatMap(evidence(_, rule).toOption),
        escalated = Ledger.Escalated.Regular,
        pair = answer.pair.flatMap(pairOf)
      )
    }
    (built, checked.collect { case Left(reason) => reason })

  private def evidence(answer: Evidence, rule: Rule): Either[Reason, Ledger.Evidence] =
    val raw = Words.citekeyText(answer.citekey)
    val quote = Words.raw(answer.quote).trim
    for
      _ <- Either.cond(quote.nonEmpty, (), Words.refused(Words.At(s"[[$raw]]"), "give the record's sentence"))
      record <- Words.citekey(raw).flatMap(rule.records.record).toRight(Words.unknownCitekey(raw))
      ratio <- recorded(answer.quote, record, rule.minRatio).toRight(Words.notInRecord(citekey = raw, quote = quote))
    yield Ledger.Evidence(
      citekey = record.citekey,
      offset = answer.offset.map(offset => Ledger.Evidence.Offset.lift.carried(offset)),
      quote = Words.trimmed[Ledger.Evidence.Quote](answer.quote),
      ratio = ratio
    )

  private def proposal(answer: Proposal, rule: Rule): Option[ApprovalService.SourceProposal] =
    val kind = Words.lowered(answer.kind)
    for
      record <- Words.citekey(Words.citekeyText(answer.citekey)).flatMap(rule.records.record)
      _ <- recorded(answer.quote, record, rule.minRatio)
      _ <- Option.when(Words.stated(answer.evidence).nonEmpty)(())
      proposed <- kind match
        case "status" =>
          answer.status
            .map(Words.lowered)
            .filter(Words.statuses.contains)
            .map(status =>
              Words.proposal(
                kind = "status",
                citekey = record.citekey,
                status = Some(status),
                edge = None,
                target = None,
                evidence = answer.evidence,
                quote = answer.quote
              )
            )
        case "edge" =>
          for
            edge <- answer.edgeKind.map(Words.lowered).filter(Words.edges.contains)
            target <- answer.target
              .flatMap(text => Words.citekey(Words.citekeyText(text)))
              .filter(target => target != record.citekey)
              .flatMap(rule.records.record)
          yield Words.proposal(
            kind = "edge",
            citekey = record.citekey,
            status = None,
            edge = Some(edge),
            target = Some(target.citekey),
            evidence = answer.evidence,
            quote = answer.quote
          )
        case _ => None
    yield proposed

  private def verdictOf(
      stated: Text,
      found: Vector[Ledger.Finding],
      round: RunSteps.Round
  ): Either[Reason, ReviewArticle.Verdict] =
    val derived = ReviewArticle.Verdict.of(found)
    (Words.verdict(stated), round) match
      case (None, RunSteps.Round.More) if Words.stated(stated).isEmpty         => Left(Words.verdictMissing)
      case (None, RunSteps.Round.More)                                         => Left(Words.verdictUnknown(stated))
      case (Some(said), RunSteps.Round.More) if said.ordinal > derived.ordinal => Left(Words.verdictShown(said))
      case _                                                                   => Right(derived)

  private def settled(
      reasons: Vector[Reason],
      verdict: Either[Reason, ReviewArticle.Verdict],
      found: Vector[Ledger.Finding],
      round: RunSteps.Round
  )(build: ReviewArticle.Verdict -> ReviewArticle.Report): Either[RunSteps.Feedback, ReviewArticle.Report] =
    val all = reasons ++ verdict.left.toOption.toVector
    if all.nonEmpty && round == RunSteps.Round.More then Left(Words.feedback(all))
    else Right(build(verdict.getOrElse(ReviewArticle.Verdict.of(found))))

  private def checked(
      prior: Prior,
      answers: Vector[Check],
      round: RunSteps.Round,
      minRatio: MinRatio
  ): (Vector[Ledger.Check], Vector[Reason]) =
    if prior.asked.isEmpty then (Vector.empty, Vector.empty)
    else
      val body = Words.body(prior.body)
      val asked = prior.asked.map(_.id)
      def gone(finding: Ledger.Finding): Boolean =
        val quote = Words.quoted(finding.quote)
        quote.trim.isEmpty || found(quote = quote, body = body, minRatio = minRatio).isEmpty
      val results = answers.map { answer =>
        val idText = Words.raw(answer.id).trim
        val id = Ledger.Finding.Id.lift.carried(Words.make(idText))
        val quote = Words.raw(answer.quote).trim
        val note = Words.raw(answer.note).trim
        val label = Words.At(s"check of $idText")
        val made = prior.asked.find(_.id == id) match
          case None if idText.isEmpty    => Left(Words.checkId(asked))
          case None                      => Left(Words.refused(label, Words.askedOnly(asked)))
          case Some(_) if quote.nonEmpty =>
            if found(quote = quote, body = body, minRatio = minRatio).nonEmpty then
              Right(Words.check(id = id, fixed = answer.fixed, quote = quote, note = note))
            else Left(Words.refused(label, s"\"${quote.take(80)}\" is not in the current article"))
          case Some(finding) if gone(finding) =>
            Right(Words.check(id = id, fixed = answer.fixed, quote = "", note = note))
          case Some(_) =>
            Left(
              Words.refused(
                label,
                if answer.fixed == Ledger.Check.Fixed.Fixed then "quote the current article's words that show it fixed"
                else "quote the current article's words where the problem still is"
              )
            )
        made match
          case Right(check) if check.fixed == Ledger.Check.Fixed.Unfixed && note.isEmpty =>
            Left(Words.refused(label, "say why it is not fixed"))
          case other => other
      }
      @tailrec
      def distinct(rest: List[Ledger.Check], kept: Vector[Ledger.Check]): Vector[Ledger.Check] = rest match
        case Nil           => kept
        case check :: tail => distinct(tail, if kept.exists(_.id == check.id) then kept else kept :+ check)
      val checks = distinct(results.collect { case Right(check) => check }.toList, Vector.empty)
      val missing = asked.filterNot(id => checks.exists(_.id == id)).map(Words.checkMissing)
      val reasons = results.collect { case Left(reason) => reason } ++ missing
      round match
        case RunSteps.Round.More => (checks, reasons)
        case RunSteps.Round.Last => (checks, Vector.empty)

  private def spotChecks(
      answers: Vector[SpotCheck],
      spots: Spots,
      body: Article.Body,
      rule: Rule,
      round: RunSteps.Round
  ): (Vector[ReviewArticle.SpotCheck], Vector[Reason]) =
    if Count.number(spots.required) <= 0 then (Vector.empty, Vector.empty)
    else
      val results = answers.zipWithIndex.map { (answer, index) =>
        val raw = Words.citekeyText(answer.citekey)
        val claim = Words.raw(answer.claim).trim
        val verdict = Words.lowered(answer.verdict)
        val label = Words.At(s"spot-check ${index + 1} ([[$raw]])")
        Words.citekey(raw) match
          case None => Left(Words.refused(label, "name the cited source"))
          case Some(citekey) if spots.cited.nonEmpty && !spots.cited.contains(citekey) =>
            Left(Words.refused(label, "check a source the article cites"))
          case Some(_) if !Words.spotVerdicts.contains(verdict) =>
            Left(Words.refused(label, s"the verdict is one of ${Words.spotVerdicts.mkString(", ")}"))
          case Some(_) if claim.isEmpty || quoted(answer.claim, body, rule.minRatio).isEmpty =>
            Left(Words.refused(label, "copy the claim exactly from the article"))
          case Some(_) =>
            evidence(Evidence(citekey = answer.citekey, offset = None, quote = answer.recordQuote), rule).map(checked =>
              ReviewArticle.SpotCheck(
                citekey = checked.citekey,
                claim = ReviewArticle.SpotCheck.Claim.lift.carried(Words.make(claim)),
                verdict = ReviewArticle.SpotCheck.Verdict.lift.carried(Words.make(verdict)),
                recordQuote = checked.quote,
                ratio = checked.ratio,
                tool = ReviewArticle.SpotCheck.Tool("get_source")
              )
            )
      }
      val verified = results.collect { case Right(spot) => spot }
      val sources = verified.map(_.citekey).distinct.size
      if sources >= Count.number(spots.required) || round == RunSteps.Round.Last then (verified, Vector.empty)
      else
        (
          verified,
          Words.spotsShort(sources = sources, required = Count.number(spots.required)) +:
            results.collect { case Left(reason) => reason }
        )

  private def calibrated(
      found: Vector[Ledger.Finding],
      critiques: Critiques,
      proposed: Vector[ApprovalService.SourceProposal],
      round: RunSteps.Round,
      body: Article.Body,
      minRatio: MinRatio
  ): (Vector[Ledger.Finding], Vector[Reason]) =
    val sendBack = critiques.full == Full.Full && round == RunSteps.Round.More
    val results = found.map { finding =>
      if !missingCritique(finding) || finding.severity != Ledger.Severity.Major then Right(finding)
      else
        val label = Words.At(s"${Words.raw(finding.id)} (missing-critique, major)")
        finding.pair.flatMap(pair => Critique.find(critiques.pairs, one = pair.src, other = pair.dst)) match
          case Some(pair) if pair.state == Critique.State.Open =>
            val directed = finding.modify(_.pair).setTo(Some(Words.directed(pair)))
            if pair.criticised.citing != Critique.Citing.Cited then
              Right(Words.recordedMinor(directed, Words.uncitedCriticised(pair)))
            else if Words.body(body).isEmpty then Right(directed)
            else
              Words.claimSentence(body, Words.quoted(finding.quote), minRatio) match
                case None if sendBack =>
                  Left(Words.refused(label, "quote the article's sentence that states the criticised claim"))
                case None =>
                  Right(
                    Words.recordedMinor(directed, "its quote is not in the article, so no unqualified claim is shown")
                  )
                case Some(sentence)
                    if Words.qualifiedClaim(
                      sentence = sentence,
                      quote = Words.quoted(finding.quote),
                      criticised = pair.criticised.citekey
                    ) =>
                  Right(
                    Words.recordedMinor(
                      directed,
                      s"the article already qualifies the claim: \"${sentence.trim.take(120)}\""
                    )
                  )
                case Some(_) => Right(directed)
          case Some(pair) =>
            Right(
              Words.recordedMinor(finding.modify(_.pair).setTo(Some(Words.directed(pair))), Words.answeredPair(pair))
            )
          case None if finding.pair.isEmpty && sendBack =>
            Left(Words.refused(label, "name the checklist pair it is about, as src>dst"))
          case None =>
            val awaited = finding.pair.exists(pair =>
              proposed.exists(proposal =>
                Words.raw(proposal.kind) == "edge" && proposal.target.exists(target =>
                  Words
                    .proposedPair(citekey = proposal.citekey, target = target)
                    .exists(proposedPair => same(one = proposedPair, other = pair))
                )
              )
            )
            Right(Words.recordedMinor(finding, Words.noEdge(finding.pair, awaited)))
    }
    (results.collect { case Right(finding) => finding }, results.collect { case Left(reason) => reason })

  private def notMaterial(
      answers: Vector[NotMaterial],
      found: Vector[Ledger.Finding],
      critiques: Critiques,
      round: RunSteps.Round,
      reasonChars: Count
  ): (Vector[ReviewArticle.Aside], Vector[Reason]) =
    val named =
      found.filter(finding => finding.severity == Ledger.Severity.Major && missingCritique(finding)).flatMap(_.pair)
    val results = answers.map { answer =>
      val reason = Words.raw(answer.reason).trim.replaceAll("\\s+", " ")
      val label = Words.At(s"not material ${Words.raw(answer.pair)}")
      pairOf(answer.pair) match
        case None       => Left(Words.refused(label, "name the pair as src>dst"))
        case Some(pair) =>
          Critique.find(critiques.pairs, one = pair.src, other = pair.dst) match
            case None => Left(Words.refused(label, "rule only on a pair of the critique checklist"))
            case Some(open) if open.state != Critique.State.Open =>
              Left(Words.refused(label, "rule only on an open pair"))
            case Some(open) if named.exists(held => same(one = held, other = Words.directed(open))) =>
              Left(Words.refused(label, "a missing-critique MAJOR names it; the finding stands"))
            case Some(_) if reason.isEmpty                            => Left(Words.refused(label, "give the reason"))
            case Some(_) if reason.length > Count.number(reasonChars) =>
              Left(
                Words.refused(
                  label,
                  s"the reason has ${reason.length} characters; at most ${Count.number(reasonChars)}"
                )
              )
            case Some(open) =>
              Right(
                ReviewArticle.Aside(
                  pair = Words.directed(open),
                  reason = Article.Rationale.lift.carried(Words.make(reason)),
                  by = None
                )
              )
    }
    @tailrec
    def distinct(rest: List[ReviewArticle.Aside], kept: Vector[ReviewArticle.Aside]): Vector[ReviewArticle.Aside] =
      rest match
        case Nil           => kept
        case aside :: tail =>
          distinct(
            tail,
            if kept.exists(other => same(one = other.pair, other = aside.pair)) then kept else kept :+ aside
          )
    val ok = distinct(results.collect { case Right(aside) => aside }.toList, Vector.empty)
    val ruled = found.filter(missingCritique).flatMap(_.pair) ++ ok.map(_.pair)
    val unruled = critiques.shown
      .filter(pair => pair.state == Critique.State.Open)
      .map(Words.directed)
      .filterNot(pair => ruled.exists(held => same(one = held, other = pair)))
    round match
      case RunSteps.Round.Last => (ok, Vector.empty)
      case RunSteps.Round.More =>
        (ok, Option.when(unruled.nonEmpty)(Words.unruled(unruled)).toVector ++ results.collect { case Left(r) => r })

  private def deduplicated(found: Vector[Ledger.Finding]): Vector[Ledger.Finding] =
    @tailrec
    def loop(rest: List[Ledger.Finding], kept: Vector[Ledger.Finding]): Vector[Ledger.Finding] = rest match
      case Nil             => kept
      case finding :: tail =>
        kept.indexWhere(other => Words.key(other) == Words.key(finding)) match
          case -1    => loop(tail, kept :+ finding)
          case index =>
            val joined =
              kept(index).modify(_.evidence).using(held => Words.joined(held = held, more = finding.evidence))
            loop(tail, kept.updated(index, joined))
    loop(found.toList, Vector.empty)

  private object Share extends Newtype[Double, Pure]:
    private[ReviewPanel] def ratio(share: Double): Ledger.Evidence.Ratio =
      Ledger.Evidence.Ratio.lift.carried(carry(share))

  private object Number extends Newtype[Int, Pure]:
    private[ReviewPanel] def of(number: Int): T = carry(number)

  private object Words extends Newtype[String, Pure]:
    final private[ReviewPanel] case class At(private[ReviewPanel] val place: String)

    private[ReviewPanel] def make(text: String): T = carry(text)
    private[ReviewPanel] def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String =
      unwrap(lift.carried(value))
    private[ReviewPanel] def to[B](text: String)(using target: Newtype.Lift[B, String, Pure]): B =
      target.carried(carry(text))
    private[ReviewPanel] def trimmed[B](text: Text)(using target: Newtype.Lift[B, String, Pure]): B =
      to[B](raw(text).trim)
    private[ReviewPanel] def stated(text: Text): Option[String] = Option(raw(text).trim).filter(_.nonEmpty)
    private[ReviewPanel] def lowered(text: Text): String = raw(text).trim.toLowerCase(Locale.ROOT)
    private[ReviewPanel] def quoted(quote: Ledger.Finding.Quote): String = raw(quote)
    private[ReviewPanel] def body(body: Article.Body): String = raw(body)
    private[ReviewPanel] def count(number: Int): Count = Count.lift.carried(Number.of(number))

    private[ReviewPanel] def maxEvidence: Int = 3
    private[ReviewPanel] def termThreshold: Int = 8
    private def maxLessons: Int = 3
    private def lessonChars: Int = 200

    private[ReviewPanel] def statuses: Vector[String] =
      Source.Status.values.toVector.map(_.toString.toLowerCase(Locale.ROOT))
    private[ReviewPanel] def edges: Vector[String] = Critique.kinds.map(kind => snake(kind.toString))
    private[ReviewPanel] def spotVerdicts: Vector[String] = Vector("attributable", "extrapolatory", "contradictory")
    private def slotNames: Vector[String] = Vector("question", "answer", "disagreement", "open")
    private def factualKinds: Set[String] = Set(
      "contradictory",
      "extrapolatory",
      "decorative",
      "recall",
      "date",
      "status",
      "settled-but-contested",
      "number"
    )

    private def snake(name: String): String = name.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT)

    private[ReviewPanel] def kindIs(kind: Ledger.Finding.Kind, word: String): Boolean =
      raw(kind).trim.toLowerCase(Locale.ROOT) == word
    private[ReviewPanel] def factual(kind: Ledger.Finding.Kind): Boolean =
      factualKinds(raw(kind).trim.toLowerCase(Locale.ROOT))

    private[ReviewPanel] def severity(text: Text): Option[Ledger.Severity] =
      Ledger.Severity.read(Ledger.Severity.Wire.lift.carried(carry(lowered(text))))

    private[ReviewPanel] def verdict(text: Text): Option[ReviewArticle.Verdict] =
      raw(text).trim.toUpperCase(Locale.ROOT) match
        case "PASS"  => Some(ReviewArticle.Verdict.Pass)
        case "MINOR" => Some(ReviewArticle.Verdict.Minor)
        case "MAJOR" => Some(ReviewArticle.Verdict.Major)
        case _       => None

    private[ReviewPanel] def findingId(reviewer: Ledger.Reviewer, number: Int): Ledger.Finding.Id =
      val prefix = reviewer match
        case Ledger.Reviewer.Mechanical => "M"
        case Ledger.Reviewer.Rules      => "R"
        case Ledger.Reviewer.ColdReader => "C"
        case Ledger.Reviewer.Skeptic    => "S"
      Ledger.Finding.Id.lift.carried(carry(s"$prefix$number"))

    private[ReviewPanel] def citekeyText(text: Text): String =
      raw(text).trim.stripPrefix("[[").stripSuffix("]]").trim
    private[ReviewPanel] def citekey(text: String): Option[Citekey] = Citekey.lift.parsed(carry(text)).toOption

    private[ReviewPanel] def proposedPair(citekey: Subject, target: Subject): Option[Ledger.Pair] =
      for
        from <- Citekey.lift.parsed(citekey).toOption
        to <- Citekey.lift.parsed(target).toOption
      yield Ledger.Pair(src = from, dst = to)

    private[ReviewPanel] def pair(text: String): Option[Ledger.Pair] = text.split(">", 2).map(_.trim) match
      case Array(src, dst) =>
        for
          from <- citekey(src.stripPrefix("[[").stripSuffix("]]"))
          to <- citekey(dst.stripPrefix("[[").stripSuffix("]]"))
        yield Ledger.Pair(src = from, dst = to)
      case _ => None

    private[ReviewPanel] def proposal(
        kind: String,
        citekey: Citekey,
        status: Option[String],
        edge: Option[String],
        target: Option[Citekey],
        evidence: Text,
        quote: Text
    ): ApprovalService.SourceProposal =
      ApprovalService.SourceProposal(
        kind = Approval.Kind.lift.carried(carry(kind)),
        citekey = Subject.lift.carried(citekey),
        status = status.map(word => OpenWork.Text.lift.carried(carry(word))),
        edgeKind = edge.map(word => OpenWork.Text.lift.carried(carry(word))),
        target = target.map(Subject.lift.carried(_)),
        evidence = Some(OpenWork.Text.lift.carried(carry(raw(evidence).trim))),
        quote = Some(OpenWork.Text.lift.carried(carry(raw(quote).trim)))
      )

    private[ReviewPanel] def check(
        id: Ledger.Finding.Id,
        fixed: Ledger.Check.Fixed,
        quote: String,
        note: String
    ): Ledger.Check =
      Ledger.Check(
        id = id,
        fixed = fixed,
        quote = Ledger.Closure.Quote.lift.carried(carry(quote)),
        note = Ledger.Closure.Note.lift.carried(carry(note))
      )

    private[ReviewPanel] def directed(pair: Critique): Ledger.Pair =
      Ledger.Pair(src = pair.src.citekey, dst = pair.dst.citekey)

    private[ReviewPanel] def heldNote(pair: Critique, said: Ledger.Closure.Note): Ledger.Closure.Note =
      val why =
        s"[[${raw(pair.src.citekey)}]] and [[${raw(pair.dst.citekey)}]] are still not cited in one paragraph, and no reason is stored"
      val reviewer = Option(raw(said).trim).filter(_.nonEmpty).fold("")(note => s"; the reviewer: $note")
      Ledger.Closure.Note.lift.carried(carry(s"$why (code's check)$reviewer".take(300)))

    private[ReviewPanel] def recordedMinor(finding: Ledger.Finding, why: String): Ledger.Finding =
      finding
        .modify(_.severity)
        .setTo(Ledger.Severity.Minor)
        .modify(_.issue)
        .setTo(Ledger.Finding.Issue.lift.carried(carry(s"${raw(finding.issue).trim} (recorded minor: $why)")))

    private[ReviewPanel] def uncitedCriticised(pair: Critique): String =
      s"the article does not cite [[${raw(pair.criticised.citekey)}]], so it states none of its claims"

    private[ReviewPanel] def answeredPair(pair: Critique): String =
      val ref = s"${raw(pair.src.citekey)}>${raw(pair.dst.citekey)}"
      pair.state match
        case Critique.State.Addressed => s"$ref is addressed — both sources are cited in one paragraph"
        case Critique.State.Reasoned | Critique.State.Open =>
          val reason = pair.reason.fold("")(stored => raw(stored.text)).take(160)
          s"$ref is set aside with a stored reason: \"$reason\""

    private[ReviewPanel] def noEdge(pair: Option[Ledger.Pair], awaited: Boolean): String =
      pair.fold("it names no checklist pair") { named =>
        s"no edge is recorded between [[${raw(named.src)}]] and [[${raw(named.dst)}]]" +
          (if awaited then " — its proposed edge waits for approval and joins the next run's checklist" else "")
      }

    private[ReviewPanel] def slots(said: Vector[Text]): (Vector[String], Vector[String]) =
      val none = "^(none|no\\b|nothing|n/?a\\b|all\\b|-+$|—).*".r
      val entries = said.map(lowered).filter(_.nonEmpty).filterNot(none.matches)
      val read = entries.map { entry =>
        val first = entry.takeWhile(_.isLetter)
        slotNames.find(slot => first == slot || first == slot + "s").toLeft(entry)
      }
      (read.collect { case Left(slot) => slot }.distinct, read.collect { case Right(odd) => odd }.distinct)

    final private[ReviewPanel] case class Unnumbered(
        reviewer: Ledger.Reviewer,
        severity: Ledger.Severity,
        kind: Ledger.Finding.Kind,
        where: Ledger.Finding.Where,
        quote: Ledger.Finding.Quote,
        issue: Ledger.Finding.Issue,
        fix: Ledger.Finding.Fix
    ):
      private[ReviewPanel] def numbered(id: Ledger.Finding.Id): Ledger.Finding =
        Ledger.Finding(
          id = id,
          reviewer = reviewer,
          severity = severity,
          kind = kind,
          where = where,
          quote = quote,
          issue = issue,
          fix = fix,
          evidence = Vector.empty,
          escalated = Ledger.Escalated.Regular,
          pair = None
        )

    private[ReviewPanel] def emptySlot(slot: String): Unnumbered =
      readerFinding(
        severity = Ledger.Severity.Major,
        kind = "empty-slot",
        problem = s"the explain-back has no '$slot': the article does not say it",
        fix = "state it in the opening section"
      )

    private[ReviewPanel] def termCount(terms: Int): Unnumbered =
      readerFinding(
        severity = Ledger.Severity.Minor,
        kind = "term-count",
        problem = s"$terms terms undefined (count only; the individual findings carry the severity)",
        fix = "define each on first use, and add a Glossary"
      )

    private def readerFinding(severity: Ledger.Severity, kind: String, problem: String, fix: String): Unnumbered =
      Unnumbered(
        reviewer = Ledger.Reviewer.ColdReader,
        severity = severity,
        kind = to[Ledger.Finding.Kind](kind),
        where = to[Ledger.Finding.Where]("explain-back"),
        quote = to[Ledger.Finding.Quote](""),
        issue = to[Ledger.Finding.Issue](problem),
        fix = to[Ledger.Finding.Fix](fix)
      )

    private def machine(
        severity: Ledger.Severity,
        kind: String,
        where: String,
        quote: String,
        problem: String,
        fix: String
    ): Unnumbered =
      Unnumbered(
        reviewer = Ledger.Reviewer.Mechanical,
        severity = severity,
        kind = to[Ledger.Finding.Kind](kind),
        where = to[Ledger.Finding.Where](where),
        quote = to[Ledger.Finding.Quote](quote),
        issue = to[Ledger.Finding.Issue](problem),
        fix = to[Ledger.Finding.Fix](fix)
      )

    private def headingLine: Regex = "^#{1,6}\\s+(.+?)\\s*#*\\s*$".r
    private def normalisedHeading(heading: String): String =
      heading.toLowerCase(Locale.ROOT).replaceAll("[^a-z ]", "").trim

    private[ReviewPanel] def mechanical(
        kind: Article.Kind.Word,
        body: Article.Body,
        sections: Sections,
        issues: Vector[Draft.Issue]
    ): Vector[Unnumbered] =
      val headings = raw(body).linesIterator
        .flatMap(line => headingLine.findFirstMatchIn(line.trim).flatMap(found => Option(found.group(1))))
        .map(_.trim)
        .toVector
      val fromDraft = issues.flatMap(issue => drafted(issue.flaw, headings, raw(body)))
      val required =
        if raw(kind).trim.equalsIgnoreCase("index") then Vector.empty
        else
          Vector(Vector("disagreements"), Vector("unresolved", "open questions")) ++
            Option.when(sections == Sections.Given)(Vector("not used")).toVector
      val missing = required
        .filterNot(alternatives =>
          headings.exists(heading => alternatives.exists(normalisedHeading(heading).startsWith))
        )
        .map(alternatives =>
          machine(
            severity = Ledger.Severity.Major,
            kind = "section",
            where = "headings",
            quote = "",
            problem = s"a compulsory section is missing: ${alternatives.map(name => s"'$name'").mkString(" or ")}",
            fix = "add the section"
          )
        )
      val duplicated = headings
        .groupBy(normalisedHeading)
        .values
        .filter(_.size > 1)
        .flatMap(_.headOption)
        .toVector
        .sorted
        .map(heading =>
          machine(
            severity = Ledger.Severity.Minor,
            kind = "section",
            where = heading,
            quote = s"## $heading",
            problem = "a duplicated heading",
            fix = "merge the two sections"
          )
        )
      val filler = fromDraft.collect { case (0, made) => made }
      val cited = fromDraft.collect { case (1, made) => made }
      val sectioned = fromDraft.collect { case (2, made) => made }
      val dangling = fromDraft.collect { case (3, made) => made }
      filler ++ cited ++ sectioned ++ missing ++ duplicated ++ dangling

    private def drafted(
        flaw: Draft.Flaw,
        headings: Vector[String],
        body: String
    ): Option[(Int, Unnumbered)] = flaw match
      case Draft.Flaw.Filler(matches) =>
        Some(
          0 -> machine(
            severity = Ledger.Severity.Minor,
            kind = "language",
            where = "body",
            quote = "",
            problem = s"banned filler: ${matches.map(raw(_)).mkString(", ")}",
            fix = "rewrite the sentence"
          )
        )
      case Draft.Flaw.Uncited(opening) =>
        val text = raw(opening)
        Some(
          1 -> machine(
            severity = Ledger.Severity.Major,
            kind = "citation",
            where = text.split("\\s+").take(8).mkString(" "),
            quote = text.take(200),
            problem = "a paragraph cites no source",
            fix = "cite the source the paragraph rests on, or move it to the unresolved section"
          )
        )
      case Draft.Flaw.Escaped =>
        Some(
          1 -> machine(
            severity = Ledger.Severity.Major,
            kind = "citation",
            where = "body",
            quote = "\\[\\[",
            problem = "escaped link brackets render as text and link nothing",
            fix = "write [[citekey]] unescaped"
          )
        )
      case Draft.Flaw.SourcesCited =>
        val heading = headings.find(normalisedHeading(_) == "sources cited").fold("Sources cited")(identity)
        Some(
          1 -> machine(
            severity = Ledger.Severity.Major,
            kind = "section",
            where = heading,
            quote = s"## $heading",
            problem = "a hand-written Sources cited section: code generates it",
            fix = "delete the section"
          )
        )
      case Draft.Flaw.NotUsed =>
        val heading = headings.find(normalisedHeading(_).startsWith("not used")).fold("Not used")(identity)
        Some(
          2 -> machine(
            severity = Ledger.Severity.Major,
            kind = "coverage",
            where = heading,
            quote = s"## $heading",
            problem = "a hand-written Not used section: code generates it from the filter and the stored reasons",
            fix = "delete the section; give each left-out source's reason in `reasons` instead"
          )
        )
      case Draft.Flaw.Method =>
        val line = body.linesIterator.map(_.trim).find(_.startsWith("_Method")).fold("_Method_")(identity)
        Some(
          2 -> machine(
            severity = Ledger.Severity.Major,
            kind = "coverage",
            where = "Method",
            quote = line.take(200),
            problem = "a hand-written Method note: code generates it",
            fix = "delete the note"
          )
        )
      case Draft.Flaw.Dangling(target) =>
        val name = raw(target)
        Some(
          3 -> machine(
            severity = Ledger.Severity.Major,
            kind = "citation",
            where = s"[[$name]]",
            quote = s"[[$name]]",
            problem = s"[[$name]] is neither a citekey nor an article",
            fix = "link a real citekey or article"
          )
        )
      case Draft.Flaw.Unanchored | Draft.Flaw.Ambiguous(_, _) | Draft.Flaw.Required(_) | Draft.Flaw.Textless |
          Draft.Flaw.Formatted(_) | Draft.Flaw.Empty =>
        None

    private[ReviewPanel] def drift(filtered: ReviewArticle.Snapshot.Filtered): Vector[Unnumbered] =
      filtered.drift.filter(_.targets.nonEmpty).map { drift =>
        val names = drift.targets.map(target => s"[[${raw(target)}]]")
        val shown = names.take(40).mkString(", ") + (if names.size > 40 then s" (+${names.size - 40} more)" else "")
        val count = drift.targets.size
        val plural = if count == 1 then "source" else "sources"
        val (severity, problem, fix) = drift.kind match
          case Coverage.Drift.Kind.Unplaced =>
            (
              Ledger.Severity.Major,
              s"$count $plural of the filter neither cited nor given a reason: $shown",
              "cite each one where its record bears on the question, or give its reason in `reasons` (read the record first)"
            )
          case Coverage.Drift.Kind.ReasonForCited =>
            (
              Ledger.Severity.Minor,
              s"a reason is stored for $count $plural the article cites: $shown",
              "remove the reason (an empty one in `reasons`)"
            )
          case Coverage.Drift.Kind.ReasonOutside =>
            (
              Ledger.Severity.Minor,
              s"a reason is stored for $count $plural the filter no longer returns: $shown",
              "remove the reason (an empty one in `reasons`)"
            )
        machine(severity = severity, kind = "coverage", where = "Not used", quote = "", problem = problem, fix = fix)
      }

    private[ReviewPanel] def introduced(issue: Format.Issue): Unnumbered =
      machine(
        severity = Ledger.Severity.Minor,
        kind = "formatting",
        where = "body",
        quote = "",
        problem = s"a formatting error the last edits introduced: ${raw(issue.excerpt)}",
        fix = "repair the markup"
      )

    private[ReviewPanel] def lessons(said: Vector[Text]): Vector[Ledger.Lesson.Text] =
      said
        .map(raw(_).trim)
        .filter(_.nonEmpty)
        .distinct
        .take(maxLessons)
        .map(lesson => to[Ledger.Lesson.Text](lesson.take(lessonChars)))

    private[ReviewPanel] def key(finding: Ledger.Finding): (String, String) =
      (normalised(raw(finding.where)), normalised(raw(finding.issue)))

    private[ReviewPanel] def joined(
        held: Vector[Ledger.Evidence],
        more: Vector[Ledger.Evidence]
    ): Vector[Ledger.Evidence] =
      @tailrec
      def loop(rest: List[Ledger.Evidence], kept: Vector[Ledger.Evidence]): Vector[Ledger.Evidence] = rest match
        case Nil              => kept
        case evidence :: tail =>
          val known = kept.exists(other =>
            other.citekey == evidence.citekey && normalised(raw(other.quote)) == normalised(raw(evidence.quote))
          )
          loop(tail, if known then kept else kept :+ evidence)
      loop((held ++ more).toList, Vector.empty).take(maxEvidence)

    private def normalised(text: String): String =
      Normalizer
        .normalize(text, Normalizer.Form.NFKC)
        .replace("ﬁ", "fi")
        .replace("ﬂ", "fl")
        .replaceAll("[‘’ʼ`´]", "'")
        .replaceAll("[“”„]", "\"")
        .replaceAll("[‐‑‒–—―]", "-")
        .replace("­", "")
        .toLowerCase(Locale.ROOT)
        .replaceAll("\\s+", " ")
        .trim

    private def wordsOf(text: String): Vector[String] =
      text.split("[^\\p{L}\\p{N}']+").filter(_.nonEmpty).toVector

    private def similar(one: String, other: String): Boolean =
      one == other || (min(one.length, other.length) >= 4 && abs(one.length - other.length) <= 1 &&
        oneEditApart(one = one, other = other))

    private def oneEditApart(one: String, other: String): Boolean =
      if one.length == other.length then one.indices.count(index => one(index) != other(index)) <= 1
      else
        val (short, long) = if one.length < other.length then (one, other) else (other, one)
        @tailrec
        def loop(at: Int, shift: Int): Boolean =
          if at >= short.length then true
          else if short(at) == long(at + shift) then loop(at = at + 1, shift = shift)
          else if shift == 1 then false
          else if short(at) == long(at + 1) then loop(at = at + 1, shift = 1)
          else false
        loop(at = 0, shift = 0)

    private def common(quote: Vector[String], window: Vector[String]): Int =
      @tailrec
      def rows(at: Int, previous: Vector[Int]): Int =
        if at >= quote.size then previous.lastOption.fold(0)(identity)
        else
          @tailrec
          def cells(column: Int, row: Vector[Int]): Vector[Int] =
            if column >= window.size then row
            else
              val cell =
                if similar(one = quote(at), other = window(column)) then previous(column) + 1
                else max(previous(column + 1), row(column))
              cells(column + 1, row :+ cell)
          rows(at + 1, cells(0, Vector(0)))
      rows(0, Vector.fill(window.size + 1)(0))

    private[ReviewPanel] def matched(quote: String, body: String, least: Double): Option[Double] =
      val asked = normalised(quote)
      val text = normalised(body)
      if asked.isEmpty then None
      else if text.contains(asked) then Some(1.0)
      else
        val quoteWords = wordsOf(asked)
        if quoteWords.size < 4 then None
        else
          val bodyWords = wordsOf(text)
          val heads = quoteWords.take(3).toSet
          val span = ceil(quoteWords.size * 1.3).toInt
          val best = bodyWords.indices
            .filter(index => heads.exists(head => similar(one = head, other = bodyWords(index))))
            .map { index =>
              val from = max(0, index - 3)
              common(
                quote = quoteWords,
                window = bodyWords.slice(from, min(bodyWords.size, from + span + 3))
              ).toDouble /
                quoteWords.size
            }
            .foldLeft(0.0)(max)
          Option.when(best >= least)(best)

    private def sentenceEnd: Regex = "(?<=[.!?])[\"”’)]*\\s+(?=[\\p{Lu}\"“(\\[*])".r
    private def abbreviations: Set[String] = Set(
      "al",
      "c",
      "ca",
      "cf",
      "e.g",
      "i.e",
      "etc",
      "vs",
      "fl",
      "st",
      "mt",
      "no",
      "vol",
      "pp",
      "p",
      "ed",
      "eds",
      "fig",
      "dr",
      "mr",
      "mrs",
      "ms",
      "prof",
      "ff",
      "ch",
      "repr",
      "trans",
      "n"
    )

    private def sentences(paragraph: String): Vector[String] =
      val cuts = sentenceEnd
        .findAllMatchIn(paragraph)
        .filter { found =>
          val word = paragraph
            .substring(0, found.start)
            .split("[\\s(\\[]")
            .lastOption
            .fold("")(identity)
            .stripSuffix(".")
            .stripSuffix(".")
            .replaceAll("^[^\\p{L}]+", "")
            .toLowerCase(Locale.ROOT)
          !(abbreviations(word) || (word.length == 1 && word.forall(_.isLetter)))
        }
        .map(_.end)
        .toVector
      (0 +: cuts).zip(cuts :+ paragraph.length).map((from, to) => paragraph.substring(from, to).trim).filter(_.nonEmpty)

    private[ReviewPanel] def claimSentence(body: Article.Body, quote: String, minRatio: MinRatio): Option[String] =
      val least = MinRatio.share(minRatio)
      def has(text: String): Boolean = matched(quote = quote, body = text, least = least).nonEmpty
      if quote.trim.isEmpty then None
      else
        body.paragraphs.map(paragraph => raw(paragraph.text)).find(has).map { paragraph =>
          val split = sentences(paragraph)
          (1 to min(4, split.size)).iterator
            .flatMap(size => split.sliding(size).map(_.mkString(" ")))
            .find(has)
            .fold(paragraph)(identity)
        }

    private def hedge: Regex =
      ("(?i)(?<!\\p{L})(may|might|could|probably|possibly|perhaps|likely|unlikely|uncertain|tentative|tentatively|" +
        "disputed|contested|debated|controversial|challenged|challenges|questioned|questions|doubt|doubts|doubtful|doubted|" +
        "criticised|criticized|criticises|criticizes|critics|unproven|unproved|hypothetical|speculative|conjectural|" +
        "not settled|open question|remains open|is open)(?!\\p{L})").r
    private def clauseEnd: Regex = "(;|,\\s+(?:and|but|while|whereas)\\s|\\s(?:but|whereas)\\s)".r
    private def statusLabel: String = "(contested|challenged|disputed|superseded|debunked|retracted)"

    private def window(sentence: String, quote: String): String =
      val tail = quote.split("[^\\p{L}\\p{N}]+").filter(_.nonEmpty).takeRight(3)
      if tail.isEmpty then sentence
      else
        val pattern = ("(?i)" + tail.map(Pattern.quote).mkString("[^\\p{L}\\p{N}]+")).r
        pattern.findAllMatchIn(sentence).toVector.lastOption.fold(sentence) { found =>
          val after = sentence.substring(found.end)
          val rest = clauseEnd.findFirstMatchIn(after).fold(after)(end => after.substring(0, end.start))
          sentence.substring(0, found.end) + rest
        }

    private def labelled(sentence: String, criticised: Citekey): Boolean =
      val key = raw(criticised).trim.toLowerCase(Locale.ROOT)
      val forms = (key +: Option.when(key.contains("_"))(key.takeWhile(_ != '_')).toVector).map(Pattern.quote)
      ("(?i)\\[\\[(" + forms.mkString("|") + ")\\]\\][\\s,;(—–-]{0,6}" + statusLabel).r
        .findFirstIn(sentence)
        .isDefined

    private[ReviewPanel] def qualifiedClaim(sentence: String, quote: String, criticised: Citekey): Boolean =
      hedge
        .findFirstIn("""\[\[[^\]]*\]\]""".r.replaceAllIn(window(sentence = sentence, quote = quote), " "))
        .isDefined ||
        labelled(sentence, criticised)

    private[ReviewPanel] def refused(at: At, what: String): Reason =
      Reason.lift.carried(carry(s"${at.place}: $what"))
    private[ReviewPanel] def severityUnknown(text: Text): String =
      s"the severity is major or minor, not '${raw(text)}'"
    private[ReviewPanel] def unknownCitekey(text: String): Reason =
      Reason.lift.carried(carry(s"[[$text]] is not a citekey of the corpus"))
    private[ReviewPanel] def notInRecord(citekey: String, quote: String): Reason =
      Reason.lift.carried(carry(s"\"${quote.take(80)}\" is not in the record of [[$citekey]]"))
    private[ReviewPanel] def verdictMissing: Reason =
      Reason.lift.carried(carry("give the verdict: PASS, MINOR or MAJOR"))
    private[ReviewPanel] def verdictUnknown(text: Text): Reason =
      Reason.lift.carried(carry(s"the verdict is PASS, MINOR or MAJOR, not '${raw(text)}'"))
    private[ReviewPanel] def verdictShown(verdict: ReviewArticle.Verdict): Reason =
      Reason.lift.carried(
        carry(
          s"the verdict ${verdict.toString.toUpperCase(Locale.ROOT)} is worse than your findings show: list the finding it rests on"
        )
      )
    private[ReviewPanel] def explainBack: Reason = Reason.lift.carried(carry("give the explain-back"))
    private[ReviewPanel] def slotUnknown(text: String): Reason =
      Reason.lift.carried(carry(s"'$text' is not a slot: name one of ${slotNames.mkString(", ")}"))
    private[ReviewPanel] def checkId(asked: Vector[Ledger.Finding.Id]): Reason =
      Reason.lift.carried(
        carry(s"give each check the id of the finding it is of: ${asked.map(raw(_)).mkString(", ")}")
      )
    private[ReviewPanel] def askedOnly(asked: Vector[Ledger.Finding.Id]): String =
      s"check only the findings you were asked about: ${asked.map(raw(_)).mkString(", ")}"
    private[ReviewPanel] def checkMissing(id: Ledger.Finding.Id): Reason =
      Reason.lift.carried(carry(s"${raw(id)}: give a check of it"))
    private[ReviewPanel] def unverified(sources: Int, required: Int): ReviewArticle.Line =
      ReviewArticle.Line.lift.carried(
        carry(s"rules: unverified — spot-checks: $sources of the $required required were verified on different sources")
      )
    private[ReviewPanel] def spotsShort(sources: Int, required: Int): Reason =
      Reason.lift.carried(
        carry(
          s"$sources spot-checks verified on different sources, fewer than $required: read the records of cited claims with get_source and copy the record's sentence exactly"
        )
      )
    private[ReviewPanel] def unruled(pairs: Vector[Ledger.Pair]): Reason =
      val named = pairs.map(pair => s"${raw(pair.src)}>${raw(pair.dst)}").mkString(", ")
      Reason.lift.carried(
        carry(
          s"rule on every open pair shown: $named (a missing-critique finding, or not material with a reason)"
        )
      )

    private[ReviewPanel] def feedback(reasons: Vector[Reason]): RunSteps.Feedback =
      RunSteps.Feedback.lift.carried(carry(reasons.map(raw(_)).mkString("; ")))
