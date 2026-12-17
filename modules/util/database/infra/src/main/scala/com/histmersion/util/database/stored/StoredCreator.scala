package com.histmersion
package util.database.stored

import domain.kernel.creator.Creator
import kernel.boundary.json.NewtypeJson.given

import com.augustnagro.magnum.{sql, Frag}
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

import java.util.Locale

final case class StoredCreator(
    kind: String,
    surface: Option[String],
    plugin: Option[Creator.Plugin],
    workflow: Option[Creator.Workflow],
    agent: Option[StoredCreator.Agent],
    job: Option[Creator.Job]
) derives KindlingsJsonValueCodec:
  def creator: Option[Creator] =
    val via = surface.map(StoredCreator.surfaceOf)
    val automation = plugin.isDefined || workflow.isDefined || agent.isDefined
    kind match
      case "manual" if !automation && job.isEmpty => StoredCreator.part(via).map(Creator.Manual(_))
      case "automated" if job.isEmpty             =>
        for
          known <- StoredCreator.part(via)
          agentPart <- StoredCreator.part(agent.map(_.agent))
        yield Creator.Automated(
          plugin = StoredCreator.known(plugin),
          workflow = StoredCreator.known(workflow),
          agent = agentPart,
          surface = known
        )
      case "unattributed" if !automation && job.isEmpty => via.flatten.map(Creator.Unattributed(_))
      case "unknown" if !automation && via.isEmpty      => Some(Creator.Unknown(job))
      case _                                            => None

object StoredCreator:
  final case class Agent(
      kind: String,
      definition: Option[Creator.Definition],
      provider: Option[Creator.Provider],
      model: Option[Creator.LanguageModel]
  ) derives KindlingsJsonValueCodec:
    def agent: Option[Creator.Agent] = (kind, definition, provider, model) match
      case ("code", None, None, None)                       => Some(Creator.Agent.Code)
      case ("model", Some(named), Some(served), Some(used)) =>
        Some(Creator.Agent.Model(definition = named, provider = served, model = used))
      case ("model", named, None, None) => Some(Creator.Agent.RunModels(named))
      case _                            => None

  object Agent:
    def of(agent: Creator.Agent): Agent = agent match
      case Creator.Agent.Code => Agent(kind = "code", definition = None, provider = None, model = None)
      case Creator.Agent.Model(definition, provider, model) =>
        Agent(kind = "model", definition = Some(definition), provider = Some(provider), model = Some(model))
      case Creator.Agent.RunModels(definition) =>
        Agent(kind = "model", definition = definition, provider = None, model = None)

  def of(creator: Creator): StoredCreator = creator match
    case Creator.Manual(surface) =>
      StoredCreator(
        kind = "manual",
        surface = recorded(surface).map(word),
        plugin = None,
        workflow = None,
        agent = None,
        job = None
      )
    case Creator.Automated(plugin, workflow, agent, surface) =>
      StoredCreator(
        kind = "automated",
        surface = recorded(surface).map(word),
        plugin = recorded(plugin),
        workflow = recorded(workflow),
        agent = recorded(agent).map(Agent.of),
        job = None
      )
    case Creator.Unattributed(surface) =>
      StoredCreator(
        kind = "unattributed",
        surface = Some(word(surface)),
        plugin = None,
        workflow = None,
        agent = None,
        job = None
      )
    case Creator.Unknown(job) =>
      StoredCreator(kind = "unknown", surface = None, plugin = None, workflow = None, agent = None, job = job)

  def read(document: String): Option[Creator] =
    try readFromString[StoredCreator](document).creator
    catch case _: JsonReaderException => None

  def written(creator: Creator): String = writeToString(of(creator))

  def column(creator: Creator): Frag =
    sql"""(SELECT jsonb_object_agg(field.key, field.value ORDER BY field.key COLLATE "C")
      FROM jsonb_each(${written(creator)}::jsonb) field WHERE field.value <> 'null'::jsonb)"""

  def carried(creator: Creator): Frag = sql"jsonb_strip_nulls(${written(creator)}::jsonb)"

  def word(surface: Creator.Surface): String = surface.toString.toLowerCase(Locale.ROOT)

  private def surfaceOf(stored: String): Option[Creator.Surface] = Creator.Surface.values.find(word(_) == stored)

  private def part[A](stored: Option[Option[A]]): Option[Creator.Part[A]] = stored match
    case None              => Some(Creator.Part.Unrecorded)
    case Some(Some(known)) => Some(Creator.Part.Known(known))
    case Some(None)        => None

  private def known[A](stored: Option[A]): Creator.Part[A] = stored match
    case Some(name) => Creator.Part.Known(name)
    case None       => Creator.Part.Unrecorded

  private def recorded[A](part: Creator.Part[A]): Option[A] = part match
    case Creator.Part.Known(name) => Some(name)
    case Creator.Part.Unrecorded  => None
