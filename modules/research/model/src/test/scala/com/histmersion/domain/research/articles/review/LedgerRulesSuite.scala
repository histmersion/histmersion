package com.histmersion
package domain.research.articles.review

import domain.automation.subjects.AgentRun
import domain.library.Citekey
import domain.research.articles.Slug
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class LedgerRulesSuite extends FunSuite:
  private object Typed extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)
    def text[V, D](value: V)(using Newtype.Lift[V, String, D]): String = unwrap(lift.carried(value))

  private def run: AgentRun.Id = AgentRun.Id("6a1f0c2e-0000-4000-8000-000000000001")
  private def later: AgentRun.Id = AgentRun.Id("6a1f0c2e-0000-4000-8000-000000000002")
  private def one: Ledger.Round = Ledger.Round(1)
  private def two: Ledger.Round = Ledger.Round(2)
  private def three: Ledger.Round = Ledger.Round(3)

  private def empty: Ledger = Ledger(slug = Slug("zq-tin"), entries = Vector.empty, lessons = Vector.empty, task = None)

  private def finding(
      reviewer: Ledger.Reviewer,
      severity: Ledger.Severity,
      quote: Ledger.Finding.Quote,
      issue: Ledger.Finding.Issue
  ): Ledger.Finding =
    Ledger.Finding(
      id = Ledger.Finding.Id(""),
      reviewer = reviewer,
      severity = severity,
      kind = Ledger.Finding.Kind("date"),
      where = Ledger.Finding.Where("Disagreements"),
      quote = quote,
      issue = issue,
      fix = Ledger.Finding.Fix("fix it"),
      evidence = Vector.empty,
      escalated = Ledger.Escalated.Regular,
      pair = None
    )

  private def skepticMajor: Ledger.Finding = finding(
    reviewer = Ledger.Reviewer.Skeptic,
    severity = Ledger.Severity.Major,
    quote = Ledger.Finding.Quote("The date of the wreck is argued by every recent survey"),
    issue = Ledger.Finding.Issue("the date has no support in the record")
  )

  private def rulesMinor: Ledger.Finding = finding(
    reviewer = Ledger.Reviewer.Rules,
    severity = Ledger.Severity.Minor,
    quote = Ledger.Finding.Quote("tin reached the Aegean"),
    issue = Ledger.Finding.Issue("tin is not defined")
  )

  private def rulesOther: Ledger.Finding = finding(
    reviewer = Ledger.Reviewer.Rules,
    severity = Ledger.Severity.Major,
    quote = Ledger.Finding.Quote("copper came from Cyprus alone"),
    issue = Ledger.Finding.Issue("an unsupported claim about copper")
  )

  private def mechanical(issue: Ledger.Finding.Issue): Ledger.Finding =
    finding(
      reviewer = Ledger.Reviewer.Mechanical,
      severity = Ledger.Severity.Minor,
      quote = Ledger.Finding.Quote(""),
      issue = issue
    ).modify(_.kind).setTo(Ledger.Finding.Kind("uncited")).modify(_.where).setTo(Ledger.Finding.Where("¶3"))

  private def termCount(severity: Ledger.Severity, issue: Ledger.Finding.Issue): Ledger.Finding =
    finding(
      reviewer = Ledger.Reviewer.ColdReader,
      severity = severity,
      quote = Ledger.Finding.Quote(""),
      issue = issue
    ).modify(_.kind)
      .setTo(Ledger.Finding.Kind("term-count"))
      .modify(_.where)
      .setTo(Ledger.Finding.Where("explain-back"))

  private def absorbed(ledger: Ledger, found: Vector[Ledger.Finding], round: Ledger.Round): Ledger =
    ledger.absorbed(found, run, round).ledger

  private def ids(ledger: Ledger): Vector[Ledger.Finding.Id] = ledger.entries.map(_.finding.id)

  private def status(ledger: Ledger, id: Ledger.Finding.Id): Option[Ledger.Status] = ledger.entry(id).map(_.status)

  private def check(id: Ledger.Finding.Id, fixed: Ledger.Check.Fixed): Ledger.Check =
    Ledger.Check(id = id, fixed = fixed, quote = Ledger.Closure.Quote("the new text"), note = Ledger.Closure.Note(""))

  private def answer: Ledger.Answer = Ledger.Answer(
    applied = Vector.empty,
    repaired = Vector.empty,
    notFixed = Vector.empty,
    rejected = Vector.empty,
    wontFix = Vector.empty,
    setAside = Vector.empty
  )

  private def pass: Ledger = absorbed(empty, Vector(skepticMajor, rulesMinor, rulesOther), one)

  test("absorbing numbers new findings per reviewer, in the order given"):
    val found = empty.absorbed(Vector(skepticMajor, rulesMinor, rulesOther), run, one)
    val numbered = Vector(Ledger.Finding.Id("S1"), Ledger.Finding.Id("R1"), Ledger.Finding.Id("R2"))
    assertEquals(found.findings.map(_.id), numbered)
    assertEquals(ids(found.ledger), numbered)
    assert(found.ledger.entries.forall(entry => entry.round == one && entry.run == run))

  test("law: absorbing the same findings again changes no id and adds no entry"):
    val samples = Vector(
      Vector(skepticMajor),
      Vector(rulesMinor, rulesOther),
      Vector(skepticMajor, rulesMinor, rulesOther, mechanical(Ledger.Finding.Issue("a paragraph with no [[citekey]]")))
    )
    samples.foreach { found =>
      val once = absorbed(empty, found, one)
      val twice = once.absorbed(found, run, two)
      assertEquals(ids(twice.ledger), ids(once))
      assertEquals(twice.findings.map(_.id), once.entries.map(_.finding.id))
      assertEquals(ids(once).distinct, ids(once))
    }

  test("a finding raised with other words but the same passage is the same finding"):
    val reworded = rulesMinor.modify(_.issue).setTo(Ledger.Finding.Issue("define tin at first use"))
    val again = pass.absorbed(Vector(reworded), run, two)
    assertEquals(again.findings.map(_.id), Vector(Ledger.Finding.Id("R1")))
    assertEquals(pass.entries.size, again.ledger.entries.size)

  test("a finding raised again after it was fixed is reopened, counted and told why"):
    val fixed = pass.checked(
      Ledger.Reviewer.Skeptic,
      Vector(check(Ledger.Finding.Id("S1"), Ledger.Check.Fixed.Fixed)),
      run,
      one
    )
    assertEquals(status(fixed, Ledger.Finding.Id("S1")), Some(Ledger.Status.Fixed))
    assertEquals(fixed.entry(Ledger.Finding.Id("S1")).flatMap(_.closed).map(_.by), Some(Ledger.Closure.By("skeptic")))
    val reopened = absorbed(fixed, Vector(skepticMajor), two).entry(Ledger.Finding.Id("S1"))
    assertEquals(reopened.map(_.status), Some(Ledger.Status.Open))
    assertEquals(reopened.map(_.reopened), Some(Ledger.Entry.Reopened(1)))
    assertEquals(
      reopened.flatMap(_.notFixed),
      Some(Ledger.Entry.NotFixed("fixed in pass 1, raised again in pass 2"))
    )
    assertEquals(reopened.flatMap(_.closed), None)

  test("a rejected finding raised again is escalated and carries the rejection"):
    val rejection = Ledger.Rejection(
      id = Ledger.Finding.Id("S1"),
      reason = Ledger.Reason("the record dates it"),
      citekey = Citekey("zqtin2019"),
      quote = Ledger.Closure.Quote("Its cargo dates to about 1320 BCE."),
      ratio = Ledger.Evidence.Ratio(1.0)
    )
    val rejected = pass.fixed(answer.modify(_.rejected).setTo(Vector(rejection)), run, one)
    assertEquals(status(rejected, Ledger.Finding.Id("S1")), Some(Ledger.Status.Rejected))
    assertEquals(
      rejected.lessons.map(_.text),
      Vector(Ledger.Lesson.Text("[[zqtin2019]]: the record dates it"))
    )
    val again = absorbed(rejected, Vector(skepticMajor), two).entry(Ledger.Finding.Id("S1"))
    assertEquals(again.map(_.status), Some(Ledger.Status.Open))
    assertEquals(again.map(_.finding.escalated), Some(Ledger.Escalated.Escalated))
    assertEquals(
      again.flatMap(_.notFixed),
      Some(Ledger.Entry.NotFixed("rejected before ([[zqtin2019]]): the record dates it"))
    )

  test("a declined minor stays declined unless it comes back MAJOR"):
    val declined =
      pass.fixed(
        answer.modify(_.wontFix).setTo(Vector(Ledger.Declined(Ledger.Finding.Id("R1"), Ledger.Reason("style")))),
        run,
        one
      )
    assertEquals(status(declined, Ledger.Finding.Id("R1")), Some(Ledger.Status.WontFix))
    assertEquals(
      status(absorbed(declined, Vector(rulesMinor), two), Ledger.Finding.Id("R1")),
      Some(Ledger.Status.WontFix)
    )
    val major = rulesMinor.modify(_.severity).setTo(Ledger.Severity.Major)
    assertEquals(status(absorbed(declined, Vector(major), two), Ledger.Finding.Id("R1")), Some(Ledger.Status.Open))

  test("the fixer may not decline a MAJOR; set-asides keep the pair; unanswered findings are counted"):
    val pair = Ledger.Pair(src = Citekey("zqa"), dst = Citekey("zqb"))
    val fixed = pass.fixed(
      answer
        .modify(_.applied)
        .setTo(Vector(Ledger.Finding.Id("R1")))
        .modify(_.wontFix)
        .setTo(Vector(Ledger.Declined(Ledger.Finding.Id("R2"), Ledger.Reason("no"))))
        .modify(_.setAside)
        .setTo(Vector(Ledger.SetAside(Ledger.Finding.Id("S1"), pair, Ledger.Reason("not material"))))
        .modify(_.notFixed)
        .setTo(Vector(Ledger.Declined(Ledger.Finding.Id("R2"), Ledger.Reason("left unanswered")))),
      run,
      two
    )
    assertEquals(fixed.entry(Ledger.Finding.Id("R1")).map(_.claimed), Some(Ledger.Claimed.Claimed))
    assertEquals(status(fixed, Ledger.Finding.Id("R2")), Some(Ledger.Status.Open))
    assertEquals(fixed.entry(Ledger.Finding.Id("R2")).map(_.notFixedCount), Some(Ledger.Entry.NotFixedCount(1)))
    assertEquals(
      fixed.entry(Ledger.Finding.Id("R2")).flatMap(_.notFixed),
      Some(Ledger.Entry.NotFixed("pass 2: left unanswered"))
    )
    val aside = fixed.entry(Ledger.Finding.Id("S1"))
    assertEquals(aside.map(_.status), Some(Ledger.Status.SetAside))
    assertEquals(aside.flatMap(_.finding.pair), Some(pair))
    assertEquals(aside.flatMap(_.closed).flatMap(_.quote), Some(Ledger.Closure.Quote("zqa>zqb")))
    assertEquals(fixed.claimed(Ledger.Reviewer.Rules).map(_.finding.id), Vector(Ledger.Finding.Id("R1")))

  test("a reviewer checks only its own open findings; a failed check is counted with its note"):
    val checks = Vector(
      check(Ledger.Finding.Id("R1"), Ledger.Check.Fixed.Unfixed)
        .modify(_.note)
        .setTo(Ledger.Closure.Note("still there")),
      check(Ledger.Finding.Id("S1"), Ledger.Check.Fixed.Fixed)
    )
    val checked = pass.checked(Ledger.Reviewer.Rules, checks, run, two)
    assertEquals(status(checked, Ledger.Finding.Id("S1")), Some(Ledger.Status.Open))
    val unfixed = checked.entry(Ledger.Finding.Id("R1"))
    assertEquals(unfixed.flatMap(_.notFixed), Some(Ledger.Entry.NotFixed("still there")))
    assertEquals(unfixed.map(_.notFixedCount), Some(Ledger.Entry.NotFixedCount(1)))
    assertEquals(
      pass.notes.get(Ledger.Finding.Id("R1")),
      None
    )
    val twice = checked.checked(Ledger.Reviewer.Rules, checks, run, three)
    assertEquals(
      twice.notes.get(Ledger.Finding.Id("R1")),
      Some(Ledger.Entry.Note("not fixed yet (2 times) — still there"))
    )

  test("the mechanical re-check closes what code no longer finds and keeps what recurs"):
    val uncited = mechanical(Ledger.Finding.Issue("a paragraph with no [[citekey]]"))
    val filler = mechanical(Ledger.Finding.Issue("banned filler — very"))
    val first = absorbed(empty, Vector(uncited, filler), one)
    val again = first.mechanicalRechecked(Vector(filler), run, two)
    assertEquals(again.findings.map(_.id), Vector(Ledger.Finding.Id("M2")))
    assertEquals(status(again.ledger, Ledger.Finding.Id("M1")), Some(Ledger.Status.Fixed))
    assertEquals(
      again.ledger.entry(Ledger.Finding.Id("M1")).flatMap(_.closed).flatMap(_.note),
      Some(Ledger.Closure.Note("no longer found by the checks"))
    )
    assertEquals(status(again.ledger, Ledger.Finding.Id("M2")), Some(Ledger.Status.Open))

  test("the term count is one finding: a new count replaces a stored MAJOR, a pass without one fixes it"):
    val stored = absorbed(
      empty,
      Vector(termCount(Ledger.Severity.Major, Ledger.Finding.Issue("12 terms are undefined (more than 8)"))),
      one
    )
    val counted = termCount(
      Ledger.Severity.Minor,
      Ledger.Finding.Issue("9 terms undefined (count only; the individual findings carry the severity)")
    )
    val replaced = stored.absorbed(Vector(counted), run, two)
    assertEquals(replaced.findings.map(_.id), Vector(Ledger.Finding.Id("C1")))
    assertEquals(replaced.ledger.entry(Ledger.Finding.Id("C1")).map(_.finding.severity), Some(Ledger.Severity.Minor))
    assertEquals(replaced.ledger.termCountRechecked(Vector(counted), run, two), replaced.ledger)
    val cleared = replaced.ledger.termCountRechecked(Vector.empty, run, three)
    assertEquals(status(cleared, Ledger.Finding.Id("C1")), Some(Ledger.Status.Fixed))

  test("lessons are trimmed, kept once however they are written, and only the newest fifteen stay"):
    val texts = Vector(" Quote  the record ", "quote the record", "QUOTE THE RECORD") ++
      (1 to 20).map(index => s"lesson $index")
    val lessons = texts.map(text => Ledger.Lesson.Text.lift.carried(Typed.of(text)))
    val learnt = empty.learnt(lessons, Ledger.Lesson.Source.Recheck, run, one)
    assertEquals(learnt.lessons.size, 15)
    assertEquals(learnt.lessons.lastOption.map(_.text), Some(Ledger.Lesson.Text("lesson 20")))
    val few = empty.learnt(lessons.take(3), Ledger.Lesson.Source.Recheck, run, one)
    assertEquals(few.lessons.map(_.text), Vector(Ledger.Lesson.Text("Quote the record")))

  test("a targeted pass applies each re-check: its checks, its new findings, its lessons"):
    val claimed = pass.fixed(answer.modify(_.applied).setTo(Vector(Ledger.Finding.Id("R1"))), run, one)
    val recheck = Ledger.Recheck(
      reviewer = Ledger.Reviewer.Rules,
      checks = Vector(check(Ledger.Finding.Id("R1"), Ledger.Check.Fixed.Fixed)),
      findings = Vector(
        finding(
          reviewer = Ledger.Reviewer.Rules,
          severity = Ledger.Severity.Minor,
          quote = Ledger.Finding.Quote("a regression in the new paragraph"),
          issue = Ledger.Finding.Issue("the edit broke a citation")
        )
      ),
      lessons = Vector(Ledger.Lesson.Text("keep the citation"))
    )
    val after = claimed.targetedPass(Vector.empty, Vector(recheck), run, two)
    assertEquals(status(after, Ledger.Finding.Id("R1")), Some(Ledger.Status.Fixed))
    assertEquals(status(after, Ledger.Finding.Id("R3")), Some(Ledger.Status.Open))
    assertEquals(after.lessons.map(_.source), Vector(Ledger.Lesson.Source.Recheck))

  test("a full pass re-checks code's findings, applies each reviewer's checks, then absorbs the panel"):
    val full = Ledger.Pass(
      mechanical = Vector.empty,
      checks = Vector(
        Ledger.Checked(Ledger.Reviewer.Skeptic, Vector(check(Ledger.Finding.Id("S1"), Ledger.Check.Fixed.Fixed)))
      ),
      cold = Some(Vector.empty),
      findings = Vector(rulesOther)
    )
    val after = pass.fullPass(full, later, two)
    assertEquals(status(after, Ledger.Finding.Id("S1")), Some(Ledger.Status.Fixed))
    assertEquals(after.entries.size, 3)
    assertEquals(after.entry(Ledger.Finding.Id("S1")).flatMap(_.closed).map(_.run), Some(later))

  test("the final pass defers a MAJOR it finds new, never one raised again or a regression"):
    val before = pass.checked(
      Ledger.Reviewer.Rules,
      Vector(check(Ledger.Finding.Id("R2"), Ledger.Check.Fixed.Fixed)),
      run,
      one
    )
    val fresh = finding(
      reviewer = Ledger.Reviewer.Skeptic,
      severity = Ledger.Severity.Major,
      quote = Ledger.Finding.Quote("a sentence the final pass reads for the first time"),
      issue = Ledger.Finding.Issue("a new objection")
    )
    val broken = finding(
      reviewer = Ledger.Reviewer.Skeptic,
      severity = Ledger.Severity.Major,
      quote = Ledger.Finding.Quote("text the run wrote itself and got wrong"),
      issue = Ledger.Finding.Issue("a factual error in the revision")
    )
    val raisedMajor = rulesMinor.modify(_.severity).setTo(Ledger.Severity.Major)
    val after = absorbed(before, Vector(fresh, broken, rulesOther, raisedMajor), three)
    val deferral = before.deferredFinal(after, later, found => found.issue == broken.issue)
    assertEquals(deferral.deferred, Vector(Ledger.Finding.Id("R1"), Ledger.Finding.Id("S2")))
    assert(deferral.ledger.entry(Ledger.Finding.Id("S2")).exists(_.deferredIn(later)))
    assert(!deferral.ledger.entry(Ledger.Finding.Id("S3")).exists(_.deferredIn(later)))
    assert(!deferral.ledger.entry(Ledger.Finding.Id("R2")).exists(_.deferredIn(later)))

  test("law: the final pass over an unchanged ledger defers nothing"):
    Vector(empty, pass, absorbed(pass, Vector(skepticMajor), two)).foreach { ledger =>
      val deferral = ledger.deferredFinal(ledger, later, _ => false)
      assertEquals(deferral.deferred, Vector.empty)
      assertEquals(deferral.ledger, ledger)
    }

  test("the backlog item lists the open MAJORs as master wrote it, and is recognised again"):
    val text = pass.backlog(run, Ledger.Backlog.Chars(1500))
    assertEquals(
      text,
      Some(
        Ledger.Backlog(
          "review-article [[zq-tin]]: 2 open MAJORs — S1 (Disagreements): the date has no support in the record; " +
            "R2 (Disagreements): an unsupported claim about copper (agent run 6a1f0c2e)"
        )
      )
    )
    assert(text.exists(Ledger.Backlog.collapsed(Slug("zq-tin"), _)))
    assert(!text.exists(Ledger.Backlog.collapsed(Slug("zq-copper"), _)))
    assert(Ledger.Backlog.legacy(Slug("zq-tin"), Ledger.Backlog("review-article [[zq-tin]]: MAJOR S1 the date")))
    assertEquals(empty.backlog(run, Ledger.Backlog.Chars(1500)), None)

  test("a long backlog item is cut to its limit, keeping its head and its run"):
    val many = absorbed(
      empty,
      (1 to 30).toVector.map(index =>
        finding(
          reviewer = Ledger.Reviewer.Skeptic,
          severity = Ledger.Severity.Major,
          quote = Ledger.Finding.Quote.lift.carried(Typed.of(s"quoted passage number $index of a long article")),
          issue = Ledger.Finding.Issue.lift.carried(Typed.of(s"objection $index"))
        ).modify(_.where).setTo(Ledger.Finding.Where.lift.carried(Typed.of(s"Section $index")))
      ),
      one
    )
    assertEquals(many.openMajors.size, 30)
    val text = many.backlog(run, Ledger.Backlog.Chars(200)).getOrElse(fail("no backlog item"))
    assert(Ledger.Backlog.collapsed(Slug("zq-tin"), text))
    assertEquals(Typed.text(text).length, 200)
    assert(Typed.text(text).endsWith("… (agent run 6a1f0c2e)"))

  test("stubborn findings are the open pair findings found not fixed often enough"):
    val paired = skepticMajor.modify(_.pair).setTo(Some(Ledger.Pair(src = Citekey("zqa"), dst = Citekey("zqb"))))
    val ledger = absorbed(empty, Vector(paired), one)
    val failed = Vector(check(Ledger.Finding.Id("S1"), Ledger.Check.Fixed.Unfixed))
    val once = ledger.checked(Ledger.Reviewer.Skeptic, failed, run, two)
    val twice = once.checked(Ledger.Reviewer.Skeptic, failed, run, three)
    assertEquals(once.stubborn(Ledger.Entry.NotFixedCount(2)), Vector.empty)
    assertEquals(twice.stubborn(Ledger.Entry.NotFixedCount(2)).map(_.finding.id), Vector(Ledger.Finding.Id("S1")))
