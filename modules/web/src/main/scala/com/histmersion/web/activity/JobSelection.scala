package com.histmersion
package web.activity

import api.jobs.JobInfo
import kernel.boundary.dom.DomValue
import web.kernel.route.Hashed

final case class JobSelection(status: Option[JobInfo.Status], kind: Option[JobInfo.Kind]) derives CanEqual

object JobSelection:
  def none: JobSelection = JobSelection(status = None, kind = None)

  def entry[T](text: String)(using dom: DomValue[T]): Option[T] =
    Option.when(text.nonEmpty)(text).flatMap(value => dom.read(value).toOption)

  given hashed: Hashed[JobSelection]:
    private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

    def entries(selection: JobSelection): Vector[Hashed.Entry] =
      Vector(
        selection.status.map(value => Hashed.Entry(key = "jobStatus", text = written(value))),
        selection.kind.map(value => Hashed.Entry(key = "jobKind", text = written(value)))
      ).flatten.filter(_.text.nonEmpty)

    def state(entries: Vector[Hashed.Entry]): JobSelection =
      def last(key: String): Option[String] = entries.filter(_.key == key).map(_.text).filter(_.nonEmpty).lastOption
      JobSelection(
        status = last("jobStatus").flatMap(entry[JobInfo.Status]),
        kind = last("jobKind").flatMap(entry[JobInfo.Kind])
      )
