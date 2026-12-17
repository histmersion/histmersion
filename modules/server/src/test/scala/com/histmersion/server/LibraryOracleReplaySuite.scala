package com.histmersion
package server

import domain.library.oracle.LibraryOracle
import domain.library.oracle.LibraryOracle.{Planned, Snapshot}
import util.database.{Instance, TestDatabase}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, SyncBackend}
import sttp.model.Uri

import java.util.Locale

import scala.concurrent.duration.Duration

final class LibraryOracleReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  private def answers: OracleAnswer = OracleAnswer(OracleAnswer.names(LibraryOracle.resource("names.tsv")))

  private def replayed(snapshot: Snapshot): Vector[(String, OracleAnswer.Block)] =
    LibraryOracle.files.flatMap { file =>
      val blocks = OracleAnswer.blocks(LibraryOracle.resource(s"$file.txt"))
      LibraryOracle.planned(file).zip(blocks).collect {
        case ((step, Planned.Replayed(on)), block) if on.ordinal == snapshot.ordinal =>
          assertEquals(block.name, step.name)
          (file, block)
      }
    }

  private def written(snapshot: Snapshot): Vector[(String, OracleAnswer.Block)] =
    if snapshot.ordinal != Snapshot.Crafted.ordinal then Vector.empty
    else
      LibraryOracle.files.flatMap { file =>
        val blocks = OracleAnswer.blocks(LibraryOracle.resource(s"$file.txt"))
        LibraryOracle.planned(file).zip(blocks).collect {
          case ((step, Planned.Written), block) if LibraryOracleReplay.posted(step.name).isDefined =>
            assertEquals(block.name, step.name)
            (file, block)
        }
      }

  private def get(backend: SyncBackend, port: Int, path: String): String =
    val answer = basicRequest.get(Uri.unsafeParse(s"http://127.0.0.1:$port$path")).send(backend)
    answers.of(answer.code.code, answer.body.merge)

  private def posted(backend: SyncBackend, port: Int, post: LibraryOracleReplay.Post): String =
    val answer = basicRequest
      .post(Uri.unsafeParse(s"http://127.0.0.1:$port${post.path}"))
      .header("Content-Type", "application/json")
      .body(post.body)
      .send(backend)
    answers.of(answer.code.code, answer.body.merge)

  private def called(backend: SyncBackend, port: Int, call: LibraryOracleReplay.Call): (Boolean, String) =
    val request =
      s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"${call.tool}","arguments":${call.arguments}}}"""
    val body = basicRequest
      .post(Uri.unsafeParse(s"http://127.0.0.1:$port/mcp"))
      .header("Content-Type", "application/json")
      .body(request)
      .send(backend)
      .body
      .merge
    val result = readFromString(body)(using JsonCodec.jsonValueCodec).asObject.flatMap(_("result")).flatMap(_.asObject)
    val refused = result.flatMap(_("isError")).flatMap(_.asBoolean).contains(true)
    val text = result
      .flatMap(_("content"))
      .flatMap(_.asArray)
      .flatMap(_.headOption)
      .flatMap(_.asObject)
      .flatMap(_("text"))
      .flatMap(_.asString)
      .getOrElse(body)
    (refused, answers.tool(text))

  private def replay(snapshot: Snapshot): Vector[String] =
    val suite = s"replay${snapshot.toString.toLowerCase(Locale.ROOT)}"
    TestDatabase.scratchQuery(suite) { settings =>
      TestDatabase.opened(settings, Instance.Holder("library-oracle-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        TestDatabase.scripted(
          suite = suite,
          script = LibraryOracle.resource(s"fixture-${snapshot.toString.toLowerCase(Locale.ROOT)}.sql")
        )
        LibraryOracleServer.served(database) { (client, port) =>
          replayed(snapshot).flatMap { (file, block) =>
            LibraryOracleReplay.expected(file = file, step = block.name) match
              case LibraryOracleReplay.Expected.NotYet(_)                     => None
              case expected if LibraryOracleReplay.call(block.name).isDefined =>
                val call = LibraryOracleReplay.call(block.name).getOrElse(fail(s"no call for ${block.name}"))
                val (refused, actual) = called(client, port, call)
                val wanted = expected match
                  case LibraryOracleReplay.Expected.Reworded(adjusted, _) => Some(adjusted(block.answer))
                  case LibraryOracleReplay.Expected.Refused(_)            => None
                  case LibraryOracleReplay.Expected.Same | LibraryOracleReplay.Expected.Without(_, _) |
                      LibraryOracleReplay.Expected.SameStatus(_) | LibraryOracleReplay.Expected.NotYet(_) =>
                    Some(block.answer)
                wanted match
                  case Some(text) if refused || actual != text =>
                    Some(s"$file: ${block.name}\n--- master\n$text\n--- next${
                        if refused then " (refused)" else ""
                      }\n$actual")
                  case None if !refused => Some(s"$file: ${block.name}: master refused, next answered\n$actual")
                  case _                => None
              case expected @ (LibraryOracleReplay.Expected.Same | LibraryOracleReplay.Expected.Without(_, _) |
                  LibraryOracleReplay.Expected.SameStatus(_) | LibraryOracleReplay.Expected.Reworded(_, _) |
                  LibraryOracleReplay.Expected.Refused(_)) =>
                val actual = LibraryOracleReplay.posted(block.name) match
                  case Some(post) => posted(client, port, post)
                  case None       =>
                    get(
                      client,
                      port,
                      LibraryOracleReplay.path(block.name).getOrElse(fail(s"no request for ${block.name}"))
                    )
                (expected: LibraryOracleReplay.Expected) match
                  case LibraryOracleReplay.Expected.Same if actual != block.answer =>
                    Some(s"$file: ${block.name}\n--- master\n${block.answer}\n--- next\n$actual")
                  case LibraryOracleReplay.Expected.Without(fields, _)
                      if actual != OracleAnswer.without(block.answer, fields) =>
                    val trimmed = OracleAnswer.without(block.answer, fields)
                    Some(s"$file: ${block.name}\n--- master, trimmed\n$trimmed\n--- next\n$actual")
                  case LibraryOracleReplay.Expected.Reworded(adjusted, _) if actual != adjusted(block.answer) =>
                    Some(s"$file: ${block.name}\n--- master, adjusted\n${adjusted(block.answer)}\n--- next\n$actual")
                  case LibraryOracleReplay.Expected.SameStatus(_) if actual.take(4) != block.answer.take(4) =>
                    Some(s"$file: ${block.name}: master answered ${block.answer.take(3)}, next ${actual.take(3)}")
                  case LibraryOracleReplay.Expected.Same | LibraryOracleReplay.Expected.Without(_, _) |
                      LibraryOracleReplay.Expected.SameStatus(_) | LibraryOracleReplay.Expected.NotYet(_) |
                      LibraryOracleReplay.Expected.Reworded(_, _) | LibraryOracleReplay.Expected.Refused(_) =>
                    None
          } ++ written(snapshot).flatMap { (file, block) =>
            val path = LibraryOracleReplay.posted(block.name).getOrElse(fail(s"no request for ${block.name}"))
            val actual = posted(client, port, path)
            Option.when(actual != block.answer)(
              s"$file: ${block.name} (written)\n--- master\n${block.answer}\n--- next\n$actual"
            )
          }
        }
      }
    }

  Snapshot.values.foreach { snapshot =>
    test(s"master's answers on the ${snapshot.toString.toLowerCase(Locale.ROOT)} fixture are next's, over HTTP"):
      assertEquals(replay(snapshot).mkString("\n\n"), "")
  }

  test("the writes replayed as written are the edges' resolve, on the crafted fixture"):
    assertEquals(
      written(Snapshot.Crafted).map((file, block) => s"$file: ${block.name}"),
      Vector("citations: edges resolve")
    )

  test("every replayed step is served alike, answered with master's status for a recorded reason, or not yet"):
    val counted = Snapshot.values.toVector
      .flatMap(replayed)
      .map((file, block) => LibraryOracleReplay.expected(file = file, step = block.name))
      .groupMapReduce {
        case LibraryOracleReplay.Expected.Same           => "same"
        case LibraryOracleReplay.Expected.Without(_, _)  => "without"
        case LibraryOracleReplay.Expected.SameStatus(_)  => "status"
        case LibraryOracleReplay.Expected.NotYet(_)      => "not yet"
        case LibraryOracleReplay.Expected.Reworded(_, _) => "reworded"
        case LibraryOracleReplay.Expected.Refused(_)     => "refused"
      }(_ => 1)(_ + _)
    assertEquals(counted, LibraryOracleReplay.counted)
