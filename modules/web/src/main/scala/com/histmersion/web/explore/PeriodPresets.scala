package com.histmersion
package web.explore

import api.catalogue.periods.{HistoricalPeriod, PeriodsOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.kernel.time.Year
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.Element

final class PeriodPresets(
    held: Entitlements,
    transport: Fetcher,
    filter: Signal[Filter],
    choose: (Year, Year) => Unit
)(using Allowed[Permission.CatalogueRead]):
  private val shown: Var[Boolean] = Var(false)
  private val periods: Request[PeriodPresets.Asked, Vector[HistoricalPeriod]] =
    Request.of(PeriodsOperations, PeriodsOperations.Search, transport)

  private val mine: Option[MyPeriods^{this}] = held.allowed[Permission.PersonalRead].map { reading =>
    MyPeriods(held, transport, filter, chosen => picked(from = chosen.from, to = chosen.to))(using reading)
  }

  def keepable: Boolean = mine.exists(_.keepable)

  def keep(suggested: String): Unit =
    mine.foreach(_.name(suggested))
    shown.set(true)
    periods.run((None, None, None, None))

  def element: HtmlElement =
    val presetRows = periods.state.map(PeriodPresets.of).map(_.map(preset))
    div(
      Classes.of(Class.TlPresetWrap),
      mine.fold(emptyMod)(_.binders),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnGhost),
        aria.expanded <-- shown.signal,
        title := "Choose a named period (as an authority dates it for a region) and show its years",
        "Zoom to period ▾",
        onClick --> { _ =>
          shown.update(!_)
          periods.run((None, None, None, None))
        }
      ),
      onKeyDown.filter(_.key == "Escape") --> (_ => shown.set(false)),
      documentEvents(_.onPointerDown).compose(_.filter(_ => shown.now())) --> { event =>
        event.target match
          case element: Element if Option(element.closest(s".${Class.TlPresetWrap.name}")).isEmpty =>
            shown.set(false)
          case _ => ()
      },
      ul(
        Classes.of(Class.Suggest, Class.TlPresets),
        role := "menu",
        Classes.when(shown.signal.map(!_), Class.IsHidden),
        children <-- mine.fold(presetRows)(own => own.items.combineWith(presetRows).map(_ ++ _))
      )
    )

  private def picked(from: Year, to: Year): Unit =
    shown.set(false)
    choose(from, to)

  private def preset(period: HistoricalPeriod): HtmlElement =
    li(
      Classes.of(Class.SuggestItem),
      role := "menuitem",
      span(Sidebar.written(period.label)),
      span(Classes.of(Class.Muted), Year.span(start = Some(period.period.start), end = Some(period.period.end))),
      onClick --> (_ => picked(from = period.period.start, to = period.period.end))
    )

object PeriodPresets:
  type Asked =
    (Option[PeriodsOperations.Query], Option[PeriodsOperations.Region], Option[Year], Option[Year])

  def of(loaded: Loaded[Vector[HistoricalPeriod]]): Vector[HistoricalPeriod] =
    loaded.shown.fold(Vector.empty[HistoricalPeriod])(_.filter(_.preset.isDefined))
