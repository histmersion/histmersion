package com.histmersion
package domain.automation.stored

import domain.automation.agents.{Checkpoint, JsonCheckpoint}
import kernel.Newtype

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class JsonCheckpointSuite extends FunSuite:
  test("checkpoint JSON retains nested values, escaping and non-BMP text"):
    val codec = JsonCheckpoint.of[JsonCheckpointSuite.Payload]
    val value = JsonCheckpointSuite.Payload(Vector("Aé😀", "line\n\"quoted\""), Some(7))
    assertEquals(codec.read(codec.write(value)), Right(value))
    assertEquals(codec.write(value), Checkpoint.Output("""{"words":["Aé😀","line\n\"quoted\""],"number":7}"""))

  test("a checkpoint in a different schema is refused"):
    val codec = JsonCheckpoint.of[JsonCheckpointSuite.Payload]
    Vector("null", "[]", "{\"words\":7}", "not JSON").foreach { written =>
      assert(codec.read(JsonCheckpointSuite.Written.output(written)).isLeft)
    }

object JsonCheckpointSuite:
  private object Written extends Newtype[String, Pure]:
    def output(value: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(value))

  final case class Payload(words: Vector[String], number: Option[Int]) derives KindlingsJsonValueCodec, CanEqual
