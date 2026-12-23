package com.histmersion
package cli

import api.library.Citekey
import api.library.collections.Collection
import api.library.sources.Source
import cli.kernel.{Exit, Shell, Transport}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class CollectionServerSuite extends FunSuite:
  private val key = Citekey("writer2020_atlas")
  private val metadata = Collection.Export(
    key,
    Source.Title("A local atlas"),
    Vector(Source.Author("Ada Writer")),
    None,
    None,
    None,
    None,
    Vector.empty,
    None,
    None,
    Some(Source.CalibreId("1")),
    Collection.Flag(literal = false)
  )

  test("the remote half uses the existing metadata, gaps and acknowledgement endpoints with authentication"):
    val calls: AtomicReference[Vector[Transport.Request]] = AtomicReference(Vector.empty)
    val transport = Transport.scripted { request =>
      val _ = calls.updateAndGet(_ :+ request)
      assertEquals(request.key, Some("fixture-token"))
      val url = request.url.toString
      val body = if url.endsWith("/api/citekeys") then """["writer2020_atlas"]"""
      else if url.contains("/calibre/meta?") then writeToString(metadata)
      else if url.contains("/calibre/gaps?") then
        writeToString(Collection.Export.Listed(Collection.Count(1L), Vector(metadata)))
      else if url.endsWith("/calibre/pushed") then
        assertEquals(
          readFromString[Collection.CalibrePush](request.body.getOrElse(fail("no acknowledgement body"))),
          Collection.CalibrePush(key, Source.CalibreId("2"))
        )
        writeToString(Collection.Recorded(key, Source.CalibreId("2"), Collection.Flag(literal = true)))
      else fail(url)
      Right(Transport.Answer(200, body))
    }
    CollectionServer.live(
      transport,
      Shell.Reach(server = Some("https://corpus.example"), key = Some("fixture-token"))
    ) { server =>
      assertEquals(server.metadata(key), Right(metadata))
      assertEquals(server.records, Right(Vector(metadata)))
      assertEquals(server.gaps(Some(Collection.Limit(3))).map(_.count), Right(Collection.Count(1L)))
      assertEquals(
        server.pushed(Collection.CalibrePush(key, Source.CalibreId("2"))).map(_.ok),
        Right(Collection.Flag(literal = true))
      )
    }
    assertEquals(calls.get().size, 5)

  test("remote refusals, malformed replies, unreachable servers and missing URLs retain distinct exits"):
    val reach = Shell.Reach(server = Some("https://corpus.example"), key = None)
    val refused = Transport.scripted(_ =>
      Right(
        Transport.Answer(
          403,
          """{"outcome":"Refused","problems":[{"group":"grant","case":"NotPermitted","text":"not permitted"}]}"""
        )
      )
    )
    assertEquals(CollectionServer.live(refused, reach)(_.metadata(key)).left.map(_.exit), Left(Exit.Refused))
    val garbled = Transport.scripted(_ => Right(Transport.Answer(200, "not json")))
    assertEquals(CollectionServer.live(garbled, reach)(_.metadata(key)).left.map(_.exit), Left(Exit.Fault))
    val down = Transport.scripted(request => Left(Transport.Unreachable(request.url, "fixture refusal")))
    assertEquals(CollectionServer.live(down, reach)(_.metadata(key)).left.map(_.exit), Left(Exit.Unreachable))
    assertEquals(
      CollectionServer.live(down, Shell.Reach(server = None, key = None))(_.metadata(key)).left.map(_.exit),
      Left(Exit.Usage)
    )
