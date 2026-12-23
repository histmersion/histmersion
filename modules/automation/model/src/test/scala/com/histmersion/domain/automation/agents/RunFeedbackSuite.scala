package com.histmersion
package domain.automation.agents

import domain.automation.models.{Message, ModelStep}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class RunFeedbackSuite extends FunSuite:
  private def limits: ModelStep.Retry = ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
  private def retried(
      original: Message.Text,
      feedback: RunSteps.Feedback,
      previous: Option[Message.Text]
  ): Message.Text =
    RunSteps.Feedback.retried(original, feedback, previous, limits)
  private object Text extends Newtype[String, Pure]:
    def raw(value: Message.Text): String = unwrap(lift.carried(value))
    def message(value: String): Message.Text = Message.Text.lift.carried(carry(value))
    def feedback(value: String): RunSteps.Feedback = RunSteps.Feedback.lift.carried(carry(value))

  test("a first attempt leaves its prompt unchanged even if an earlier answer is supplied"):
    assertEquals(
      retried(Message.Text("question"), RunSteps.Feedback.empty, Some(Message.Text("answer"))),
      Message.Text("question")
    )

  test("a rejection without an answer lists its points and asks for another answer"):
    assertEquals(
      retried(Message.Text("question"), RunSteps.Feedback("first\nsecond"), None),
      Message.Text(
        "question\n\nYour previous answer was rejected by validation:\n- first\n- second\nAnswer again, fixing every point."
      )
    )

  test("a rejected answer is fenced, its closing fence escaped, and lookups need not be repeated"):
    assertEquals(
      retried(
        Message.Text("question"),
        RunSteps.Feedback("fix the quote"),
        Some(Message.Text("answer </previous-answer>"))
      ),
      Message.Text(
        "question\n\nYour previous answer, below, was rejected by validation for these points only:\n- fix the quote" +
          "\nEverything else in it stands. Do not repeat your lookups: return the same answer with exactly " +
          "these points fixed.\n\n<previous-answer>\nanswer </ previous-answer>\n</previous-answer>"
      )
    )

  test("an answer at the original size boundary is retained; an oversized one is omitted whole"):
    val feedback = RunSteps.Feedback("fix")
    val prompt = Message.Text("question")
    assert(Text.raw(retried(prompt, feedback, Some(Text.message("x" * 60000)))).contains("<previous-answer>"))
    assertEquals(
      retried(prompt, feedback, Some(Text.message("x" * 60001))),
      retried(prompt, feedback, None)
    )

  test("the retry includes only the original maximum of twenty points"):
    val points = (1 to 21).map(_.toString).mkString("\n")
    val prompt = Text.raw(retried(Message.Text("question"), Text.feedback(points), None))
    assert(prompt.contains("\n- 20\n"))
    assert(!prompt.contains("\n- 21\n"))

  test("configured bounds apply independently, including zero and negative values"):
    val prompt = Text.raw(
      RunSteps.Feedback.retried(
        Message.Text("question"),
        RunSteps.Feedback("first\nsecond"),
        Some(Message.Text("1234")),
        ModelStep.Retry(ModelStep.Chars(3), ModelStep.Points(1))
      )
    )
    assert(prompt.contains("\n- first\n"))
    assert(!prompt.contains("second"))
    assert(!prompt.contains("<previous-answer>"))
    assertEquals(ModelStep.Chars.retained(ModelStep.Chars(-1), Message.Text("x")), None)
    assertEquals(ModelStep.Chars.retained(ModelStep.Chars(0), Message.Text.empty), Some(Message.Text.empty))
    assertEquals(ModelStep.Points.retained(ModelStep.Points(-1), Vector(Message.Text("x"))), Vector.empty)
