package com.histmersion
package web.activity

import api.log.{LogEvent, LogPage}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.activity.Activity.Tab as ActivityTab
import web.kernel.route.Hashed

final case class LogSelection(
    trace: Option[LogEvent.Trace],
    job: Option[LogEvent.Key],
    source: Option[LogEvent.Key],
    problem: Option[LogEvent.ProblemId]
) derives CanEqual:
  def asked(tab: ActivityTab, config: UiConfig, before: Option[LogPage.Cursor]): LogPage.Asked =
    LogPage.Asked(
      trace = trace,
      label = None,
      job = job,
      run = None,
      source = source,
      problem = problem,
      kind = Option.when(tab == ActivityTab.Problems)(LogPage.Kind("ProblemRaised")),
      since = None,
      until = None,
      limit = Some(LogPage.Limit.lift.rewrapped(config.pageSize)),
      before = before,
      from = None
    )

object LogSelection:
  def none: LogSelection = LogSelection(trace = None, job = None, source = None, problem = None)

  def entry[T](text: String)(using dom: DomValue[T]): Option[T] =
    Option.when(text.nonEmpty)(text).flatMap(value => dom.read(value).toOption)

  given hashed: Hashed[LogSelection]:
    private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

    def entries(selection: LogSelection): Vector[Hashed.Entry] =
      Vector(
        selection.trace.map(value => Hashed.Entry(key = "logTrace", text = written(value))),
        selection.job.map(value => Hashed.Entry(key = "logJob", text = written(value))),
        selection.source.map(value => Hashed.Entry(key = "logSource", text = written(value))),
        selection.problem.map(value => Hashed.Entry(key = "logProblem", text = written(value)))
      ).flatten

    def state(entries: Vector[Hashed.Entry]): LogSelection =
      def last(key: String): Option[String] = entries.filter(_.key == key).map(_.text).filter(_.nonEmpty).lastOption
      LogSelection(
        trace = last("logTrace").flatMap(entry[LogEvent.Trace]),
        job = last("logJob").flatMap(entry[LogEvent.Key]),
        source = last("logSource").flatMap(entry[LogEvent.Key]),
        problem = last("logProblem").flatMap(entry[LogEvent.ProblemId])
      )
