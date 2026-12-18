package com.histmersion
package api.automation.agents

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import java.time.Instant

@encodedName("AgentStateEntry")
final case class AgentState(key: AgentState.Key, value: AgentState.Value, updatedAt: AgentState.At)
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object AgentState:
  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Value = Value.T
  object Value extends Newtype[String, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]

  type Done = Done.T
  object Done extends Newtype[Boolean, Pure]

  def markdown(entry: AgentState): Markdown =
    Markdown.lines(
      Vector(
        s"# `${entry.key.shown}`",
        "",
        "```json",
        entry.value.shown,
        "```  ",
        s"_Updated: ${entry.updatedAt.shown}_"
      )
    )

  def listed(entries: Vector[AgentState]): Markdown =
    if entries.isEmpty then Markdown.lines(Vector("_No agent state entries._"))
    else
      Markdown.lines(
        Vector(s"### ${entries.size.toString} key(s)", "") ++ entries.map { entry =>
          val value = entry.value.shown
          val short = if value.length > 80 then value.take(77) + "…" else value
          s"- `${entry.key.shown}` = $short"
        }
      )

  @encodedName("AgentStateDeleted")
  final case class Deleted(key: Key, deleted: Done) derives KindlingsJsonValueCodec, KindlingsSchema

  object Deleted:
    def markdown(deleted: Deleted): Markdown =
      Markdown.lines(Vector(s"Deleted agent state key '${deleted.key.shown}'."))

  object Asked:
    import kernel.boundary.json.WireConfig.Strict.given

    @encodedName("AgentStatePut")
    final case class Put(value: Value) derives KindlingsJsonValueCodec, KindlingsSchema

  export Asked.Put
