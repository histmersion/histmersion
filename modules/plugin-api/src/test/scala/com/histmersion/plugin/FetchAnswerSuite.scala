package com.histmersion
package plugin

import com.histmersion.util.problem.{External, Problem}

class FetchAnswerSuite extends munit.FunSuite:

  private val name = Problem.Upstream.Name("zq-host")
  private val url = Problem.Upstream.Url("https://zq.example/f.pdf")

  private def http(status: Problem.Upstream.Status): Problem =
    Problem.Upstream.Http.here(name, url, status, External.ReplyExcerpt(""))

  private val forbidden = http(Problem.Upstream.Status(403))
  private val unauthorized = http(Problem.Upstream.Status(401))
  private val payment = http(Problem.Upstream.Status(402))
  private val tooMany = http(Problem.Upstream.Status(429))
  private val unavailable = http(Problem.Upstream.Status(503))
  private val missing = http(Problem.Upstream.Status(404))

  private def kind(answer: Fetch): String = answer match
    case Fetch.Found(_)            => "found"
    case Fetch.Miss(absence, _)    => s"miss ${absence.productPrefix}"
    case Fetch.Refused(refusal, _) => s"refused ${refusal.productPrefix}"

  test("a failed request reads as the answer it stands for"):
    assertEquals(
      kind(Fetch.failed(Problem.Upstream.Challenged.here(name, url, Problem.Upstream.Status(403)))),
      "refused BotChallenge"
    )
    assertEquals(kind(Fetch.failed(forbidden)), "refused BotChallenge")
    assertEquals(kind(Fetch.failed(unauthorized)), "refused NoEntitlement")
    assertEquals(kind(Fetch.failed(payment)), "refused NoEntitlement")
    assertEquals(kind(Fetch.failed(tooMany)), "miss RateLimited")
    assertEquals(kind(Fetch.failed(unavailable)), "miss Unanswered")
    assertEquals(kind(Fetch.failed(missing)), "miss NotHeld")
    assertEquals(kind(Fetch.failed(Problem.Upstream.Limited(name, None))), "miss RateLimited")
    assertEquals(kind(Fetch.failed(Problem.Upstream.Offline(name, None))), "miss Unanswered")
    assertEquals(
      kind(Fetch.failed(Problem.Upstream.Unreachable.here(name, url, External.Reported.of("refused")))),
      "miss Unanswered"
    )
    assertEquals(
      kind(Fetch.failed(Problem.NotFound.Entity(Problem.TypeName("Copy"), Problem.Raw("x")))),
      "miss NotHeld"
    )

  test("firstFound without a copy keeps the most telling answer: a refusal, then no answer, else the fetcher's own"):
    assertEquals(
      kind(
        Fetch.firstFound(Iterator(missing, unavailable, forbidden, tooMany).map(Fetch.failed), Fetch.failed(missing))
      ),
      "refused BotChallenge"
    )
    assertEquals(
      kind(Fetch.firstFound(Iterator(missing, tooMany, missing).map(Fetch.failed), Fetch.failed(missing))),
      "miss RateLimited"
    )
    assertEquals(kind(Fetch.firstFound(Iterator.empty, Fetch.failed(unavailable))), "miss Unanswered")
    assertEquals(
      kind(Fetch.firstFound(Iterator(missing).map(Fetch.failed), Fetch.failed(unavailable))),
      "miss Unanswered"
    )

  private val first = Problem.Upstream.Url("https://a.example/1")
  private val second = Problem.Upstream.Url("https://b.example/2")

  private def page(at: Problem.Upstream.Url): Fetch = Fetch.Miss(
    Fetch.Absence.NotHeld,
    Problem.Upstream.BadReply.here(
      name,
      at,
      Problem.Upstream.Shape.Document,
      External.Reported("a web page, not a PDF")
    )
  )
  private val noCopy =
    Fetch.Miss(Fetch.Absence.NotHeld, Problem.NotFound.Entity(Problem.TypeName("Copy"), Problem.Raw("x")))

  private def pageAt(answer: Fetch): Option[Problem.Upstream.Url] = answer match
    case Fetch.Miss(_, Problem.Upstream.BadReply(_, at, _, _, _)) => Some(at)
    case _                                                        => None

  private def isNoCopy(answer: Fetch): Boolean = answer match
    case Fetch.Miss(_, _: Problem.NotFound.Entity) => true
    case _                                         => false

  test("firstFound with no stronger answer keeps the first URL that answered a page, not the bare no copy (#176)"):
    val pages = Iterator(Fetch.failed(missing), page(first), page(second))
    assertEquals(pageAt(Fetch.firstFound(pages, noCopy)), Some(first))
    assertEquals(kind(Fetch.firstFound(Iterator(page(first), Fetch.failed(tooMany)), noCopy)), "miss RateLimited")
    assert(isNoCopy(Fetch.firstFound(Iterator(Fetch.failed(missing)), noCopy)))
