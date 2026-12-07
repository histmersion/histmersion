package com.histmersion.util.plugins.guard

import com.histmersion.domain.kernel.problem.Fault
import com.histmersion.plugin.api.{Http, Log, Plugin, SourceFetcher}
import com.histmersion.util.http.{Address, Header, Http as Outbound, HttpProblem, Response, Status, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.plugins.CopyLimit
import com.histmersion.util.plugins.guard.probe.ChainProbe
import com.histmersion.util.storage.Content
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class HostDownloadSuite extends FunSuite:
  private val pdf = Response(Status(200), Vector.empty, ChainProbe.pdfContent)
  private val firstPublic = Address.of(Vector[Byte](93, 1, 2, 3))
  private val thenPrivate = Address.of(Vector[Byte](10, 0, 0, 7))
  private val page = Response(Status(200), Vector.empty, Content.utf8("<html>" + "x" * 2048))
  private val silent = new Log:
    def info(line: Log.Line): Unit = ()
    def warn(line: Log.Line): Unit = ()

  private def moved(location: Header.Value): Response =
    Response(Status(302), Vector(Header(Header.Name("Location"), location)), Content.utf8(""))

  private def downloading(
      web: Map[Url, Response],
      limit: CopyLimit = CopyLimit(1048576L)
  ): (HostDownload^, AtomicReference[Vector[Url]]) =
    val sent = AtomicReference(Vector.empty[Url])
    val outbound = Outbound.scripted(
      request => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url))),
      host =>
        if host == Url.Host("intranet.zq.example") then Right(Vector(Address.of(Vector[Byte](10, 0, 0, 7))))
        else if host == Url.Host("mixed.zq.example") then
          Right(Vector(Address.of(Vector[Byte](93, 1, 2, 3)), Address.of(Vector[Byte](127, 0, 0, 1))))
        else if host == Url.Host("nowhere.zq.example") then
          Left(
            NonEmptyVector.one(
              HttpProblem.Unreachable(Url("https://nowhere.zq.example/"), Fault(Fault.Failure("zq"), None))
            )
          )
        else Right(Vector(Address.of(Vector[Byte](93, 1, 2, 3)))),
      (request, _, _) =>
        val _ = sent.updateAndGet(_ :+ request.url)
        Right(web.getOrElse(request.url, Response(Status(404), Vector.empty, Content.utf8(""))))
    )
    (HostDownload(outbound, limit), sent)

  private def fetched(download: HostDownload^, urls: String*): SourceFetcher.Fetched =
    download.fetch(urls.toVector.map(ChainProbe.copy), silent)

  private val notHeld = SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)
  private val outside =
    SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
  private val garbled =
    SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))

  private def foundAt(fetched: SourceFetcher.Fetched): Option[Option[SourceFetcher.File.Url]] = fetched match
    case SourceFetcher.Fetched.Found(file) => Some(file.url)
    case SourceFetcher.Fetched.Miss(_, _) | SourceFetcher.Fetched.Refused(_, _) | SourceFetcher.Fetched.Elsewhere(_) |
        SourceFetcher.Fetched.AfterCopies(_, _) =>
      None

  test("page reads use the same public HTTPS policy, return the resolved URL and enforce the body limit"):
    val origin = Url("https://repo.zq.example/item")
    val resolved = Url("https://cdn.zq.example/moved/item")
    val (download, sent) =
      downloading(Map(origin -> moved(Header.Value("https://cdn.zq.example/moved/item")), resolved -> page))
    assertEquals(
      download.read(Http.Url("https://repo.zq.example/item")).map(_.url),
      Right(Http.Url("https://cdn.zq.example/moved/item"))
    )
    assertEquals(sent.get(), Vector(origin, resolved))
    val before = sent.get()
    assertEquals(
      download.read(Http.Url("https://mixed.zq.example/page")),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    assertEquals(
      download.read(Http.Url("http://repo.zq.example/item")),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    assertEquals(sent.get(), before)
    val (bounded, _) = downloading(Map(origin -> page), CopyLimit(10L))
    assertEquals(
      bounded.read(Http.Url("https://repo.zq.example/item")),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
    )

  test("the host verifies an advertised checksum before accepting a copy"):
    val url = Url("https://repo.zq.example/a.pdf")
    val (download, _) = downloading(Map(url -> pdf))
    val checksum = "a5e8175a069c9c8233b45d30a88cbcd7"
    def checked(sum: String): SourceFetcher.Fetched =
      download.fetch(
        Vector(
          SourceFetcher.Copy(
            SourceFetcher.File.Source("repository"),
            SourceFetcher.File.Url("https://repo.zq.example/a.pdf"),
            SourceFetcher.File.Extension("pdf"),
            None,
            Some(SourceFetcher.Copy.Md5.of(sum))
          )
        ),
        silent
      )
    assert(foundAt(checked(checksum)).isDefined)
    assertEquals(checked("bad"), garbled)

  test("a public https copy is downloaded; no copies is a miss"):
    val (download, sent) = downloading(Map(Url("https://repo.zq.example/a.pdf") -> pdf))
    assertEquals(
      foundAt(fetched(download, "https://repo.zq.example/a.pdf")),
      Some(Some(SourceFetcher.File.Url("https://repo.zq.example/a.pdf")))
    )
    assertEquals(fetched(download), notHeld)
    assertEquals(sent.get(), Vector(Url("https://repo.zq.example/a.pdf")))

  test("plain http, a host with any private, loopback or link-local address: refused and never sent"):
    val (download, sent) = downloading(Map.empty)
    assertEquals(fetched(download, "http://repo.zq.example/a.pdf"), outside)
    assertEquals(fetched(download, "https://intranet.zq.example/a.pdf"), outside)
    assertEquals(fetched(download, "https://mixed.zq.example/a.pdf"), outside)
    assertEquals(fetched(download, "file:///etc/passwd"), outside)
    assertEquals(sent.get(), Vector.empty)

  test("a redirect to a private host is refused; the first hop alone was sent"):
    val (download, sent) = downloading(
      Map(Url("https://repo.zq.example/a.pdf") -> moved(Header.Value("https://intranet.zq.example/a.pdf")))
    )
    assertEquals(fetched(download, "https://repo.zq.example/a.pdf"), outside)
    assertEquals(sent.get(), Vector(Url("https://repo.zq.example/a.pdf")))

  test("a redirect to plain http is refused"):
    val (download, sent) =
      downloading(Map(Url("https://repo.zq.example/a.pdf") -> moved(Header.Value("http://repo.zq.example/a.pdf"))))
    assertEquals(fetched(download, "https://repo.zq.example/a.pdf"), outside)
    assertEquals(sent.get().size, 1)

  test("public redirects are followed, five at most"):
    val chain = Map(
      Url("https://repo.zq.example/0") -> moved(Header.Value("/1")),
      Url("https://repo.zq.example/1") -> moved(Header.Value("https://cdn.zq.example/2")),
      Url("https://cdn.zq.example/2") -> pdf
    )
    val (download, _) = downloading(chain)
    assertEquals(
      foundAt(fetched(download, "https://repo.zq.example/0")),
      Some(Some(SourceFetcher.File.Url("https://repo.zq.example/0")))
    )
    val (looping, sent) = downloading(Map(Url("https://repo.zq.example/x") -> moved(Header.Value("/x"))))
    assertEquals(
      fetched(looping, "https://repo.zq.example/x"),
      SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unanswered, Plugin.Failure.Unreachable)
    )
    assertEquals(sent.get().size, 6)

  test("a copy named a PDF that is none, or larger than the limit, is no copy; the next copy is tried"):
    val (download, _) = downloading(
      Map(Url("https://repo.zq.example/page") -> page, Url("https://repo.zq.example/a.pdf") -> pdf)
    )
    assertEquals(fetched(download, "https://repo.zq.example/page"), garbled)
    assertEquals(
      foundAt(fetched(download, "https://repo.zq.example/page", "https://repo.zq.example/a.pdf")),
      Some(Some(SourceFetcher.File.Url("https://repo.zq.example/a.pdf")))
    )
    val (small, _) = downloading(Map(Url("https://repo.zq.example/a.pdf") -> pdf), CopyLimit(1024L))
    assertEquals(fetched(small, "https://repo.zq.example/a.pdf"), garbled)

  private def rebinding(web: Map[Url, Response]): (HostDownload^, AtomicReference[Vector[(Url, Address)]]) =
    val asked = AtomicReference(Map.empty[Url.Host, Int])
    val connected = AtomicReference(Vector.empty[(Url, Address)])
    val outbound = Outbound.scripted(
      request => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url))),
      host =>
        val before = asked.getAndUpdate(seen => seen.updated(host, seen.getOrElse(host, 0) + 1))
        Right(Vector(if before.getOrElse(host, 0) == 0 then firstPublic else thenPrivate))
      ,
      (request, at, _) =>
        val _ = connected.updateAndGet(_ :+ (request.url -> at))
        Right(web.getOrElse(request.url, Response(Status(404), Vector.empty, Content.utf8(""))))
    )
    (HostDownload(outbound, CopyLimit(1048576L)), connected)

  test("a resolver that answers public, then private, cannot redirect the connection: it goes to the checked address"):
    val (download, connected) = rebinding(Map(Url("https://rebind.zq.example/a.pdf") -> pdf))
    assertEquals(
      foundAt(fetched(download, "https://rebind.zq.example/a.pdf")),
      Some(Some(SourceFetcher.File.Url("https://rebind.zq.example/a.pdf")))
    )
    assertEquals(connected.get(), Vector(Url("https://rebind.zq.example/a.pdf") -> firstPublic))

  test("every redirect hop is resolved once, checked, and connected to the address checked"):
    val (download, connected) = rebinding(
      Map(
        Url("https://rebind.zq.example/0") -> moved(Header.Value("https://hop.zq.example/1")),
        Url("https://hop.zq.example/1") -> moved(Header.Value("https://rebind.zq.example/2"))
      )
    )
    assertEquals(fetched(download, "https://rebind.zq.example/0"), outside)
    assertEquals(
      connected.get(),
      Vector(Url("https://rebind.zq.example/0") -> firstPublic, Url("https://hop.zq.example/1") -> firstPublic)
    )

  test("a host that does not resolve is unanswered; a refusal is a bot challenge"):
    val (download, _) = downloading(
      Map(Url("https://repo.zq.example/403") -> Response(Status(403), Vector.empty, Content.utf8("")))
    )
    assertEquals(
      fetched(download, "https://nowhere.zq.example/a.pdf"),
      SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unanswered, Plugin.Failure.Unreachable)
    )
    assertEquals(
      fetched(download, "https://repo.zq.example/403"),
      SourceFetcher.Fetched.Refused(
        SourceFetcher.Refusal.BotChallenge,
        Plugin.Failure.Refused(Plugin.Failure.Reason("the upstream refused the request"))
      )
    )

  test("the PDF marker must fit inside the first 1024 bytes and the body must exceed them"):
    def probe(text: String): Boolean = Guarded.pdf(Content.utf8(text).toBytes)
    assert(probe("x" * 1020 + "%PDF" + "x"))
    assert(!probe("x" * 1021 + "%PDF"))
    assert(!probe("x" * 1020 + "%PDF"))
    assert(probe("%PDF" + "x" * 1021))
