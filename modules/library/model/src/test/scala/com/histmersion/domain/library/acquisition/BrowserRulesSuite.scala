package com.histmersion
package domain.library.acquisition

import domain.kernel.time.Year
import domain.library.Citekey

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class BrowserRulesSuite extends FunSuite:
  test("generation descriptors distinguish part boundaries and preserve their order"):
    val first = Attempt.Generation.chain(Vector(Attempt.Generation.Part("ab"), Attempt.Generation.Part("c")))
    val second = Attempt.Generation.chain(Vector(Attempt.Generation.Part("a"), Attempt.Generation.Part("bc")))
    assertNotEquals(first, second)
    assertNotEquals(
      first,
      Attempt.Generation.chain(Vector(Attempt.Generation.Part("c"), Attempt.Generation.Part("ab")))
    )
    assertNotEquals(
      Attempt.Generation.chain(Vector.empty),
      Attempt.Generation.chain(Vector(Attempt.Generation.Part("")))
    )

  test("the browser item names the work, its legal location and the command that supplies the file"):
    val doi = Work.Doi("10.5555/zq.gold")
    val work = Work
      .empty(doi)
      .modify(_.authors)
      .setTo(Vector(Work.Author("Fay Zqgold"), Work.Author("A Reader")))
      .modify(_.year)
      .setTo(Some(Year(2022L)))
      .modify(_.title)
      .setTo(Some(Work.Title(" Gold open access ")))
      .modify(_.oaStatus)
      .setTo(Some(Work.OaStatus(" GOLD ")))
      .modify(_.oaUrl)
      .setTo(Some(Work.Url("https://repo.zq.example/paper")))
    assertEquals(
      Worklist.Text.browser(work, doi, Citekey("zqa_gold")),
      Worklist.Text(
        "Fay Zqgold et al. (2022). Gold open access. https://doi.org/10.5555/zq.gold — gold open access at https://repo.zq.example/paper, but no script may download it: download it in the browser, then histmersion ingest <file> --citekey zqa_gold"
      )
    )
    assertEquals(
      Worklist.Text.browser(Work.empty(doi), doi, Citekey("zqa_gold")),
      Worklist.Text(
        "10.5555/zq.gold. https://doi.org/10.5555/zq.gold — open access, but no script may download it: download it in the browser, then histmersion ingest <file> --citekey zqa_gold"
      )
    )

  test("browser attempts retain every typed answer except an unauthorised fetcher that was never called"):
    val missed = Vector(
      Fetching.Absence.NoIdentifier -> Attempt.Said.NoIdentifier,
      Fetching.Absence.NotHeld -> Attempt.Said.NotHeld,
      Fetching.Absence.Unanswered -> Attempt.Said.Unanswered,
      Fetching.Absence.RateLimited -> Attempt.Said.RateLimited,
      Fetching.Absence.Unconfigured -> Attempt.Said.Unconfigured
    ).map((absence, said) => Fetching.Said.Missed(absence, Fetching.Failure.NotFound) -> said)
    val refused = Vector(
      Fetching.Refusal.BotChallenge -> Attempt.Said.BotChallenge,
      Fetching.Refusal.LendingOnly -> Attempt.Said.LendingOnly,
      Fetching.Refusal.NoEntitlement -> Attempt.Said.NoEntitlement,
      Fetching.Refusal.LicenceForbids -> Attempt.Said.LicenceForbids
    ).map((refusal, said) => Fetching.Said.Refused(refusal, Fetching.Failure.NotFound) -> said)
    (missed ++ refused :+ (Fetching.Said.Failed -> Attempt.Said.Unanswered)).foreach { (answer, said) =>
      val stored = BrowserAcquiring.answer(Fetching.Answer(Fetching.Fetcher("fixture"), answer))
      assertEquals(stored.map(_.said), Some(said))
      assertEquals(stored.map(_.fetcher), Some(Attempt.Provider("fixture")))
    }
    assertEquals(BrowserAcquiring.answer(Fetching.Answer(Fetching.Fetcher("forbidden"), Fetching.Said.Withheld)), None)
    val refusal = BrowserAcquiring.answer(
      Fetching.Answer(
        Fetching.Fetcher("fixture"),
        Fetching.Said
          .Refused(Fetching.Refusal.BotChallenge, Fetching.Failure.Refused(Fetching.Reason("A challenge page")))
      )
    )
    assertEquals(refusal.map(_.why.text), Some(AcquisitionIssue.Text("A challenge page")))
    val invalid = BrowserAcquiring.answer(
      Fetching.Answer(
        Fetching.Fetcher("fixture"),
        Fetching.Said.Missed(Fetching.Absence.Unconfigured, Fetching.Failure.Invalid(Fetching.Field("api-key")))
      )
    )
    assertEquals(
      invalid.map(_.why.data),
      Some(
        AcquisitionIssue.Value.Fields(
          Vector(
            AcquisitionIssue.Key("field") ->
              AcquisitionIssue.Value.Text(AcquisitionIssue.Text("api-key"))
          )
        )
      )
    )
