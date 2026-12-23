package com.histmersion
package plugins.aicli

import plugin.api.{AiFailure, AiRuntime, AiTurn, Settings}

enum ArgvWord derives CanEqual:
  case Plain, Optionlike

object ArgvWord:
  def of(text: String): ArgvWord =
    if text.nonEmpty && !text.startsWith("-") && text.forall(char => char.isLetterOrDigit || "._:/-@+[]".contains(char))
    then Plain
    else Optionlike

  def model(command: Settings.Key, model: AiTurn.Request.Model): Either[AiFailure, Unit] =
    checked(command, what = "model", text = model.plain)

  def step(command: Settings.Key, request: AiRuntime.Step): Either[AiFailure, Unit] =
    model(command, request.model).flatMap(_ =>
      request.role.fold(Right(()))(role => checked(command, what = "role", text = role.plain))
    )

  private def checked(command: Settings.Key, what: String, text: String): Either[AiFailure, Unit] =
    Either.cond(
      of(text) == Plain,
      (),
      AiFailure.Unusable(
        command,
        AiFailure.Reason.of(s"the $what name is not a plain word (letters, digits and . _ : / - @ + [ ]): $text")
      )
    )
