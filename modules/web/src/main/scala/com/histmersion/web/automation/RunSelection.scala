package com.histmersion
package web.automation

import api.automation.agents.RunInfo
import kernel.boundary.dom.DomValue
import web.kernel.route.Hashed

final case class RunSelection(status: Option[RunInfo.Status], pipeline: Option[RunInfo.Pipeline]) derives CanEqual

object RunSelection:
  def none: RunSelection = RunSelection(status = None, pipeline = None)

  def entry[T](text: String)(using dom: DomValue[T]): Option[T] =
    Option.when(text.nonEmpty)(text).flatMap(value => dom.read(value).toOption)

  given hashed: Hashed[RunSelection]:
    private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

    def entries(selection: RunSelection): Vector[Hashed.Entry] =
      Vector(
        selection.status.map(value => Hashed.Entry(key = "runStatus", text = written(value))),
        selection.pipeline.map(value => Hashed.Entry(key = "runPipeline", text = written(value)))
      ).flatten.filter(_.text.nonEmpty)

    def state(entries: Vector[Hashed.Entry]): RunSelection =
      def last(key: String): Option[String] = entries.filter(_.key == key).map(_.text).filter(_.nonEmpty).lastOption
      RunSelection(
        status = last("runStatus").flatMap(entry[RunInfo.Status]),
        pipeline = last("runPipeline").flatMap(entry[RunInfo.Pipeline])
      )
