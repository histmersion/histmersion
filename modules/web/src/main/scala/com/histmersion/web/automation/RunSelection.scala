package com.histmersion
package web.automation

import api.automation.agents.RunInfo
import kernel.boundary.dom.DomValue
import web.kernel.route.Hashed

import hearth.kindlings.optics.syntax.*

final case class RunSelection(
    status: Option[RunInfo.Status],
    pipeline: Option[RunInfo.Pipeline],
    origin: Option[RunInfo.Origin] = None,
    manager: Option[RunInfo.Manager] = None,
    provider: Option[RunInfo.Provider] = None,
    model: Option[RunInfo.Model] = None
) derives CanEqual:
  def withStatus(chosen: Option[RunInfo.Status]): RunSelection = this.modify(_.status).setTo(chosen)
  def withPipeline(chosen: Option[RunInfo.Pipeline]): RunSelection = this.modify(_.pipeline).setTo(chosen)
  def withOrigin(chosen: Option[RunInfo.Origin]): RunSelection = this.modify(_.origin).setTo(chosen)
  def withManager(chosen: Option[RunInfo.Manager]): RunSelection = this.modify(_.manager).setTo(chosen)
  def withProvider(chosen: Option[RunInfo.Provider]): RunSelection = this.modify(_.provider).setTo(chosen)
  def withModel(chosen: Option[RunInfo.Model]): RunSelection = this.modify(_.model).setTo(chosen)
  def filtered: Boolean = pipeline.isDefined || origin.isDefined || manager.isDefined || provider.isDefined ||
    model.isDefined

object RunSelection:
  def none: RunSelection = RunSelection(status = None, pipeline = None)

  def entry[T](text: String)(using dom: DomValue[T]): Option[T] =
    Option.when(text.nonEmpty)(text).flatMap(value => dom.read(value).toOption)

  given hashed: Hashed[RunSelection]:
    private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

    def entries(selection: RunSelection): Vector[Hashed.Entry] =
      Vector(
        selection.status.map(value => Hashed.Entry(key = "runStatus", text = written(value))),
        selection.pipeline.map(value => Hashed.Entry(key = "runPipeline", text = written(value))),
        selection.origin.map(value => Hashed.Entry(key = "runOrigin", text = written(value))),
        selection.manager.map(value => Hashed.Entry(key = "runManager", text = written(value))),
        selection.provider.map(value => Hashed.Entry(key = "runProvider", text = written(value))),
        selection.model.map(value => Hashed.Entry(key = "runModel", text = written(value)))
      ).flatten.filter(_.text.nonEmpty)

    def state(entries: Vector[Hashed.Entry]): RunSelection =
      def last(key: String): Option[String] = entries.filter(_.key == key).map(_.text).filter(_.nonEmpty).lastOption
      RunSelection(
        status = last("runStatus").flatMap(entry[RunInfo.Status]),
        pipeline = last("runPipeline").flatMap(entry[RunInfo.Pipeline]),
        origin = last("runOrigin").flatMap(entry[RunInfo.Origin]),
        manager = last("runManager").flatMap(entry[RunInfo.Manager]),
        provider = last("runProvider").flatMap(entry[RunInfo.Provider]),
        model = last("runModel").flatMap(entry[RunInfo.Model])
      )
