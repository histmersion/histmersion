package com.histmersion
package web.layout

import api.kernel.style.Class
import api.settings.instance.UiConfig
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.window

import scala.scalajs.js.JavaScriptException

enum PageWidth derives CanEqual:
  case Phone, Tablet, Wide

  def narrow: Boolean = this != PageWidth.Wide

  def classes: Seq[Class] = this match
    case PageWidth.Phone  => Seq(Class.IsNarrow, Class.IsPhone)
    case PageWidth.Tablet => Seq(Class.IsNarrow, Class.IsTablet)
    case PageWidth.Wide   => Seq.empty

object PageWidth:
  type Span = Span.T

  object Span extends Newtype[Int, Pure]:
    def configured(pixels: UiConfig.Pixels): Span = lift.carried[UiConfig.Pixels, Pure](pixels)

    def measured(pixels: Int): Span = carry(pixels)

    extension (span: Span) def within(limit: Span): Boolean = unwrap(span) <= unwrap(limit)

  enum Pointer derives CanEqual:
    case Fine, Coarse

  final case class Limits(phoneWidth: Span, phoneHeight: Span, tabletWidth: Span) derives CanEqual

  object Limits:
    def of(config: UiConfig): Limits = Limits(
      phoneWidth = Span.configured(config.narrowMaxWidthPx),
      phoneHeight = Span.configured(config.narrowMaxHeightPx),
      tabletWidth = Span.configured(config.tabletMaxWidthPx)
    )

  final case class Screen(width: Span, height: Span, pointer: Pointer) derives CanEqual:
    def laidOut(limits: Limits): PageWidth =
      if width.within(limits.phoneWidth) || (pointer == Pointer.Coarse && height.within(limits.phoneHeight)) then
        PageWidth.Phone
      else if width.within(limits.tabletWidth) then PageWidth.Tablet
      else PageWidth.Wide

  object Screen:
    private val coarse: String = "(pointer: coarse)"

    def measured(): Screen = Screen(
      width = Span.measured(window.innerWidth.toInt),
      height = Span.measured(window.innerHeight.toInt),
      pointer = pointing()
    )

    private def pointing(): Pointer =
      try if window.matchMedia(coarse).matches then Pointer.Coarse else Pointer.Fine
      catch case _: JavaScriptException => Pointer.Fine

  def of(screen: Screen, limits: Option[Limits]): PageWidth = limits.fold(PageWidth.Wide)(screen.laidOut)
