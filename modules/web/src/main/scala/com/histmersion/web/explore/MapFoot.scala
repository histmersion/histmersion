package com.histmersion
package web.explore

import api.kernel.Html
import api.kernel.style.Class
import web.kernel.map.JsValue
import web.kernel.markup.{Classes, HtmlSink}
import web.shell.{Route, SettingsSection}
import web.widgets.Icon

import com.raquo.laminar.api.L.*

final class MapFoot(
    credits: Signal[Vector[String]],
    online: Signal[Boolean],
    notice: Signal[Option[MapFoot.Notice]],
    docs: Option[String],
    go: Route => Unit
):
  private val chosen: Var[Option[MapFoot.Fold]] = Var(None)
  private val moved: Var[Boolean] = Var(false)

  def element(moves: EventStream[Unit]): HtmlElement =
    val warns = notice.map(_.exists(_.warns)).distinct
    val open = chosen.signal
      .combineWith(moved.signal, warns)
      .map((picked, away, warning) => MapFoot.opened(picked, moved = away, warns = warning))
    val label = notice.map(shown => if shown.isDefined then MapFoot.aboutLabel else MapFoot.creditsLabel).distinct
    div(
      Classes.of(Class.MapFoot),
      Classes.when(open, Class.IsOpen),
      Classes.when(warns, Class.IsMissing),
      Classes.when(credits.combineWith(notice).map((all, shown) => all.isEmpty && shown.isEmpty), Class.IsHidden),
      moves --> (_ => moved.set(true)),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnIcon, Class.BtnSm, Class.MapFootToggle),
        aria.label <-- label,
        title <-- label,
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
        child <-- notice.map(_.fold(emptyNode)(noticeView)),
        div(
          Classes.of(Class.MapCredits),
          Classes.when(credits.map(_.isEmpty), Class.IsHidden),
          span(HtmlSink(credits.map(MapFoot.markup)).bound),
          " · ",
          a(Route.followed(Route.Settings(SettingsSection.Credits), go), "Data sources")
        )
      )
    )

  private def noticeView(shown: MapFoot.Notice): HtmlElement =
    div(
      Classes.of(Class.TerrainNotice),
      role := "note",
      span(shown.text),
      docs.fold(emptyNode)(base =>
        span(
          " ",
          a(
            href := MapFoot.page(base = base, path = shown.kind.page),
            target := "_blank",
            rel := "noopener",
            shown.kind.link
          )
        )
      )
    )

object MapFoot:
  enum Fold derives CanEqual:
    case Open, Folded

  object Fold:
    def of(open: Boolean): Fold = if open then Open else Folded

  final case class Notice(text: String, kind: Notice.Kind) derives CanEqual:
    def warns: Boolean = kind != Notice.Kind.Past

  object Notice:
    enum Kind(val link: String, val page: String) derives CanEqual:
      case Past extends Kind("Why?", "exploring/web-ui.md#the-base-map")
      case Missing extends Kind("How to download it", "how-to/offline.md")
      case Lacking extends Kind("How to download it", "how-to/offline.md#the-one-time-download")

  def aboutLabel: String = "about this map: its terrain and credits"

  def creditsLabel: String = "map credits"

  def page(base: String, path: String): String = if base.endsWith("/") then s"$base$path" else s"$base/$path"

  def opened(picked: Option[Fold], moved: Boolean, warns: Boolean): Boolean =
    picked.fold(warns || !moved)(_ == Fold.Open)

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
