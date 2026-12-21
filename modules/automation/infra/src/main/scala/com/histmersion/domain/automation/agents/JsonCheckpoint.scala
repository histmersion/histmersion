package com.histmersion
package domain.automation.agents

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}

object JsonCheckpoint:
  def of[A](using JsonValueCodec[A]): RunSteps.Codec[A] = new RunSteps.Codec[A]:
    def read(output: Checkpoint.Output): Either[RunSteps.Feedback, A] =
      try Right(readFromString[A](Checkpoint.Output.text(output)))
      catch case _: JsonReaderException => Left(RunSteps.Feedback("the checkpoint is not the step's stored shape"))

    def write(value: A): Checkpoint.Output = Checkpoint.Output.encoded(writeToString(value))
