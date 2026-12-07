package com.histmersion.plugin.testkit

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Secret
import com.histmersion.plugin.api.{Plugin, Registry, SecretVault}
import com.histmersion.plugin.testkit.recorded.Exchange
import com.histmersion.util.http.{Client, Header, Http, Method, Request, Response, Status, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.plugins.CopyLimit
import com.histmersion.util.storage.{Content, Files, Key, Location, Root}
import java.time.{Clock, Duration, Instant, ZoneOffset}
import munit.FunSuite

final class RecordingsSuite extends FunSuite:
  private val entry = Url("https://zq.example/entry")
  private val other = Url("https://zq.example/other")
  private val client = Client(
    Client.Agent("zq-kit"),
    Client.Seconds(5L),
    Client.Seconds(5L),
    Client.Streaming(Client.ChunkBytes(65536), Client.HeadBytes(65536L))
  )
  private val site = PluginHarness.Site(
    environment = Map.empty,
    clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC),
    budget = Duration.ofSeconds(5L),
    loader = getClass.getClassLoader,
    host = PluginHarness.Host.none,
    largest = CopyLimit(1048576L)
  )

  private def upstream: Http = Http.scripted(request =>
    if request.url == entry then
      Right(
        Response(
          Status(200),
          Vector(
            Header(Header.Name("Content-Type"), Header.Value("text/plain")),
            Header(Header.Name("Set-Cookie"), Header.Value("zq-session=1"))
          ),
          Content.utf8("first")
        )
      )
    else Left(NonEmptyVector.one(TestkitProblem.Unanswered(request.url)))
  )

  private def recorded(directory: Root): Unit =
    val recordings = Recordings.mounted(directory).fold(problems => fail(problems.toString), identity)
    assertEquals(recordings.cleared, Right(()))
    val wire = Wire.recording(upstream, recordings)
    val signed = Header.Hidden(Header.Name("Authorization"), Secret(Header.Value("zq-token")))
    val _ = wire.outbound.send(Request(Method.Get, entry, Vector.empty, Vector(signed), None))
    val _ = wire.outbound.send(Request.get(other))
    assertEquals(wire.problems, None)

  private def shown(answer: Either[Problems, Response]): Either[Problems, (Status, Vector[Header], String)] =
    answer.map(response => (response.status, response.headers, response.body.text))

  test("a recorded exchange keeps the status, the answer's kept headers and the body; never a credential or cookie"):
    val directory = Root("target/testkit/recorded")
    recorded(directory)
    val entries = Recordings.existing(directory).flatMap(_.all)
    assertEquals(
      entries.map(_.map(_.exchange)),
      Right(
        Vector(
          Exchange(
            Exchange.Verb("GET"),
            entry,
            Some(Status(200)),
            Vector(Exchange.Kept(Header.Name("content-type"), Header.Value("text/plain")))
          ),
          Exchange(Exchange.Verb("GET"), other, None, Vector.empty)
        )
      )
    )
    val written = Files.existing(Location.Recordings, directory).flatMap(_.read(Key("001.json"))).map(_.text)
    assert(written.exists(text => !text.contains("zq-token") && !text.contains("zq-session")), written.toString)

  test("a replay answers in the recorded order, again its last answer, and names what was never recorded"):
    val directory = Root("target/testkit/replayed")
    recorded(directory)
    val entries = Recordings.existing(directory).flatMap(_.all).fold(problems => fail(problems.toString), identity)
    val wire = Wire.replaying(entries)
    val first = shown(wire.outbound.send(Request.get(entry)))
    assertEquals(
      first,
      Right((Status(200), Vector(Header(Header.Name("content-type"), Header.Value("text/plain"))), "first"))
    )
    assertEquals(shown(wire.outbound.send(Request.get(entry))), first)
    assertEquals(
      shown(wire.outbound.send(Request.get(other))),
      Left(NonEmptyVector.one(TestkitProblem.Unanswered(other)))
    )
    val novel = Url("https://zq.example/novel")
    val _ = wire.outbound.send(Request.get(novel))
    assertEquals(wire.problems, Some(NonEmptyVector.one(TestkitProblem.Unrecorded(Vector(novel)))))

  test("a harness replays a plugin's requests offline, and fails the run when the plugin asked for more"):
    val directory = Root("target/testkit/harness")
    recorded(directory)
    val kit = Plugin.Info.Id("testkit-probe")
    val replayed = PluginHarness.run(kit, PluginHarness.Block(""), HttpMode.Replay(directory), site)(
      _.resolve(Registry.Id("probe"), SecretVault.Reference("entry"))
        .map(_.verifies(SecretVault.Revealed("opened"))(_ == _))
    )
    assertEquals(replayed, Right(Right(true)))
    val empty = Root("target/testkit/empty")
    assertEquals(Recordings.mounted(empty).flatMap(_.cleared), Right(()))
    val beyond = PluginHarness.run(kit, PluginHarness.Block(""), HttpMode.Replay(empty), site)(
      _.resolve(Registry.Id("probe"), SecretVault.Reference("entry")).isLeft
    )
    assertEquals(beyond.left.map(_.head), Left(TestkitProblem.Unrecorded(Vector(entry))))

  test("the mode follows the environment, else replays a recording, else goes live only when asked, else skips"):
    val held = Root("target/testkit/chosen")
    recorded(held)
    val none = Root("target/testkit/none")
    assertEquals(
      HttpMode.chosen(held, client, Map("HISTMERSION_PLUGIN_HTTP" -> " Record ")),
      Right(HttpMode.Record(held, client))
    )
    assertEquals(
      HttpMode.chosen(held, client, Map("HISTMERSION_PLUGIN_HTTP" -> "sideways")),
      Left(NonEmptyVector.one(TestkitProblem.UnknownMode))
    )
    assertEquals(HttpMode.chosen(held, client, Map.empty), Right(HttpMode.Replay(held)))
    assertEquals(HttpMode.chosen(none, client, Map("HISTMERSION_PLUGIN_LIVE" -> "yes")), Right(HttpMode.Live(client)))
    assertEquals(
      HttpMode.chosen(none, client, Map.empty),
      Left(NonEmptyVector.one(TestkitProblem.NothingRecorded(none)))
    )
