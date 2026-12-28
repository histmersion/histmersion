package com.histmersion
package web.kernel.markup

import api.kernel.style.Class

import com.raquo.laminar.api.L.{cls, svg, HtmlElement, Modifier, Signal, Source, StringSeqValueMapper, SvgElement}

object Classes:
  def of(classes: Class*): Modifier[HtmlElement] = cls(names(classes)*)

  def when(on: Source[Boolean], classes: Class*): Modifier[HtmlElement] = cls(names(classes)*) <-- on

  def bound(classes: Signal[Seq[Class]]): Modifier[HtmlElement] = cls <-- classes.map(names)

  def drawn(classes: Class*): Modifier[SvgElement] = svg.cls(names(classes)*)

  def drawnWhen(on: Source[Boolean], classes: Class*): Modifier[SvgElement] = svg.cls(names(classes)*) <-- on

  private def names(classes: Seq[Class]): Seq[String] = classes.map(_.name)
