package com.histmersion
package util.problem

import io.github.iltotore.iron.constraint.any.Pure

object External:

  type Reported = Reported.T
  object Reported extends Newtype[String, Pure]:

    def of(thrown: Throwable): Reported =
      val message = Option(thrown.getMessage).map(m => s": $m").getOrElse("")
      Reported(s"${thrown.getClass.getName}$message")

    def of(text: String): Reported = Reported(s"$text")

  type Stderr = Stderr.T
  object Stderr extends Newtype[String, Pure]:
    val Limit = 500

    def tail(text: String): Stderr = Stderr(s"${text.trim.takeRight(Limit)}")

  type ReplyExcerpt = ReplyExcerpt.T
  object ReplyExcerpt extends Newtype[String, Pure]:
    val Limit = 200

    def head(body: String): ReplyExcerpt = ReplyExcerpt(s"${body.take(Limit)}")

  type PluginSaid = PluginSaid.T
  object PluginSaid extends Newtype[String, Pure]:
    val Limit = 500

    def of(text: String): PluginSaid = PluginSaid(s"${text.take(Limit)}")

  type ModelSaid = ModelSaid.T
  object ModelSaid extends Newtype[String, Pure]:
    val Limit = 200

    def of(text: String): ModelSaid = ModelSaid(s"${text.take(Limit)}")
