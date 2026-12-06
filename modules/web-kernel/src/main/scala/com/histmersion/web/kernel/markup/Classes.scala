package com.histmersion.web.kernel.markup

import com.histmersion.web.kernel.style.Class
import com.raquo.laminar.api.L.{cls, HtmlElement, Modifier, Signal, Source, StringSeqValueMapper}

object Classes:
  def of(classes: Class*): Modifier[HtmlElement] = cls(names(classes)*)

  def when(on: Source[Boolean], classes: Class*): Modifier[HtmlElement] = cls(names(classes)*) <-- on

  def bound(classes: Signal[Seq[Class]]): Modifier[HtmlElement] = cls <-- classes.map(names)

  private def names(classes: Seq[Class]): Seq[String] = classes.map(_.name)
