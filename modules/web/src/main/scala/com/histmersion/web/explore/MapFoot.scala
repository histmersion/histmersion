package com.histmersion
package web.explore

import api.kernel.Html
import api.kernel.style.Class
import web.kernel.map.JsValue
import web.kernel.markup.{Classes, HtmlSink}
import web.shell.{Route, SettingsSection}
import web.widgets.Icon

import com.raquo.laminar.api.L.*

final class MapFoot(credits: Signal[Vector[String]], online: Signal[Boolean], go: Route => Unit):
  private val chosen: Var[Option[MapFoot.Fold]] = Var(None)
  private val moved: Var[Boolean] = Var(false)

  def element(moves: EventStream[Unit]): HtmlElement =
    val open = chosen.signal.combineWith(moved.signal).map((picked, away) => MapFoot.opened(picked, away))
    div(
      Classes.of(Class.MapFoot),
      Classes.when(open, Class.IsOpen),
      Classes.when(credits.map(_.isEmpty), Class.IsHidden),
      moves --> (_ => moved.set(true)),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnIcon, Class.BtnSm, Class.MapFootToggle),
        aria.label := "map credits",
        title := "map credits",
        aria.expanded <-- open,
        aria.controls := "map-foot-body",
        Icon.Info.element,
        onClick(_.sample(open)) --> (shown => chosen.set(Some(MapFoot.Fold.of(!shown))))
      ),
      span(
        Classes.of(Class.MapCreditsKeep),
        Classes.when(
          online.combineWith(open, credits).map((kept, shown, all) => !kept || shown || MapFoot.kept(all).isEmpty),
          Class.IsHidden
        ),
        HtmlSink(credits.map(all => MapFoot.markup(MapFoot.kept(all)))).bound
      ),
      div(
        Classes.of(Class.MapFootBody),
        idAttr := "map-foot-body",
        div(
          Classes.of(Class.MapCredits),
          span(HtmlSink(credits.map(MapFoot.markup)).bound),
          " · ",
          a(Route.followed(Route.Settings(SettingsSection.Credits), go), "Data sources")
        )
      )
    )

object MapFoot:
  enum Fold derives CanEqual:
    case Open, Folded

  object Fold:
    def of(open: Boolean): Fold = if open then Open else Folded

  def opened(picked: Option[Fold], moved: Boolean): Boolean = picked.fold(!moved)(_ == Fold.Open)

  def credits(style: JsValue): Vector[String] =
    style
      .field("sources")
      .entries
      .values
      .toVector
      .flatMap(_.field("attribution").asText)
      .map(_.trim)
      .filter(_.nonEmpty)
      .flatMap(_.split(" · ").toVector.map(_.trim))
      .filter(_.nonEmpty)
      .distinct
      .sorted

  def kept(credits: Vector[String]): Vector[String] = credits.filter(_.contains("OpenStreetMap")).take(1)

  def markup(credits: Vector[String]): Html = Html.joined(credits.map(Html.sanitised), Html.sanitised(" · "))
