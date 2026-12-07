package com.histmersion.upstreams.core

import scala.language.experimental.separationChecking
import com.histmersion.plugin.api.Text
import com.histmersion.plugin.api.{Credential, Http, Plugin, SourceFetcher, UpstreamBudget}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite
import scala.io.Source

final class CoreApiSuite extends FunSuite:
  private def body(text: String): Http.Answer.Body =
    Http.Answer.Body.of(Text.utf8Bytes(text))
  private def answer(text: String) = Right(Http.Answer(Http.Answer.Status(200), Map.empty, body(text)))
  private val base = CoreApi.Base("https://api.core.ac.uk/v3")
  private val credential = Credential(Credential.Setting("api-key"))

  test("a sanitized keyless CORE response replays through the metered lookup"):
    val source = Source.fromResource("core-keyless.json")
    val recorded = try source.mkString
    finally source.close()
    val budget = Budget(Right(()))
    val http = new Http:
      def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] =
        assertEquals(
          url,
          Http.Url("https://api.core.ac.uk/v3/search/works/?q=doi%3A%2210.1371%2Fjournal.pone.0227504%22&limit=1")
        )
        Right(
          Http.Answer(
            Http.Answer.Status(200),
            Map(
              Http.Header.Name("x-ratelimit-limit") -> Http.Header.Value.Text("10"),
              Http.Header.Name("x-ratelimit-remaining") -> Http.Header.Value.Text("10")
            ),
            body(recorded)
          )
        )
    val read = CoreApi(base, credential, http).lookup(SourceFetcher.Work.Doi("10.1371/journal.pone.0227504"), budget)
    assertEquals(
      read,
      Right(CoreApi.Locations(Vector.empty, Vector(CoreApi.Output("440992612"), CoreApi.Output("1025077255"))))
    )
    assertEquals(budget.reservations.get(), Vector(UpstreamBudget.Purpose.Lookup))
    assertEquals(budget.observations.get().size, 1)

  final private class Budget(allowed: Either[Plugin.Failure, Unit]) extends UpstreamBudget:
    private[CoreApiSuite] val reservations: AtomicReference[Vector[UpstreamBudget.Purpose]] = AtomicReference(
      Vector.empty
    )
    private[CoreApiSuite] val observations: AtomicReference[Vector[Either[Plugin.Failure, Http.Answer]]] =
      AtomicReference(Vector.empty)
    def take(purpose: UpstreamBudget.Purpose): Either[Plugin.Failure, Unit] =
      val _ = reservations.updateAndGet(_ :+ purpose)
      allowed
    def observe(answer: Either[Plugin.Failure, Http.Answer]): Unit =
      val _ = observations.updateAndGet(_ :+ answer)

  test("download URLs and output IDs keep order, are deduplicated and include CORE's old PDF link shape"):
    val read = CoreApi.read(body("""{"results":[
      {"downloadUrl":"https://core.ac.uk/download/pdf/123.pdf","outputs":["https://api.core.ac.uk/v3/outputs/123","https://api.core.ac.uk/v3/outputs/456"]},
      {"downloadUrl":"https://repo.zq.example/copy.pdf","outputs":["https://api.core.ac.uk/v3/outputs/456"]},
      {"downloadUrl":"","outputs":[]}] }"""))
    assertEquals(
      read.map(_.urls),
      Right(
        Vector(
          SourceFetcher.File.Url("https://core.ac.uk/download/pdf/123.pdf"),
          SourceFetcher.File.Url("https://repo.zq.example/copy.pdf")
        )
      )
    )
    assertEquals(read.map(_.outputs), Right(Vector(CoreApi.Output("123"), CoreApi.Output("456"))))
    assertEquals(CoreApi.read(body("{\"results\":[]}")), Right(CoreApi.Locations(Vector.empty, Vector.empty)))
    assert(CoreApi.read(body("{}")).isLeft)
    assert(CoreApi.read(body("<html>")).isLeft)

  test("one DOI lookup reserves Lookup before sending, carries a credential handle and observes even a failure"):
    val budget = Budget(Right(()))
    val requests = AtomicReference(Vector.empty[(Http.Url, Vector[Http.Header])])
    val failed = Plugin.Failure.RateLimited(Some(Plugin.Failure.Seconds(30L)))
    val http = new Http:
      def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] =
        assertEquals(budget.reservations.get(), Vector(UpstreamBudget.Purpose.Lookup))
        val _ = requests.updateAndGet(_ :+ (url -> headers))
        Left(failed)
    assertEquals(CoreApi(base, credential, http).lookup(SourceFetcher.Work.Doi("10.1/a b"), budget), Left(failed))
    assertEquals(
      requests.get(),
      Vector(
        Http.Url("https://api.core.ac.uk/v3/search/works/?q=doi%3A%2210.1%2Fa+b%22&limit=1") ->
          Vector(Http.Header(Http.Header.Name("Authorization"), Http.Header.Value.Bearer(credential)))
      )
    )
    assertEquals(budget.observations.get(), Vector(Left(failed)))

  test("a refused reservation sends nothing and is never observed"):
    val refusal = Plugin.Failure.RateLimited(None)
    val budget = Budget(Left(refusal))
    val http = new Http:
      def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] =
        fail("no request allowed")
    assertEquals(CoreApi(base, credential, http).lookup(SourceFetcher.Work.Doi("10.1/a"), budget), Left(refusal))
    assertEquals(budget.observations.get(), Vector.empty)

  test("each output download spends Download, is observed once, and must be a PDF"):
    val budget = Budget(Right(()))
    val http = new Http:
      def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] =
        answer("%PDF-1.4\n" + "p" * 2048)
    val found = CoreApi(base, credential, http).output(CoreApi.Output("123"), budget)
    assertEquals(
      found.map(_.url),
      Right(Some(SourceFetcher.File.Url("https://api.core.ac.uk/v3/outputs/123/download")))
    )
    assertEquals(budget.reservations.get(), Vector(UpstreamBudget.Purpose.Download))
    assertEquals(budget.observations.get().size, 1)
    val garbled = new Http:
      def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] =
        answer("<html>not a PDF</html>")
    assertEquals(
      CoreApi(base, credential, garbled).output(CoreApi.Output("123"), budget),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
    )
