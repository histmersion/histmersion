package com.histmersion
package web.kernel.route

import scala.scalajs.js.JavaScriptException
import scala.scalajs.js.URIUtils.{decodeURIComponent, encodeURIComponent}

trait Hashed[S]:
  def entries(state: S): Vector[Hashed.Entry]
  def state(entries: Vector[Hashed.Entry]): S

object Hashed:
  final case class Entry(key: String, text: String) derives CanEqual

  def fragment(entries: Vector[Entry]): String =
    entries.map(entry => s"${encodeURIComponent(entry.key)}=${encodeURIComponent(entry.text)}").mkString("&")

  def entries(fragment: String): Vector[Entry] =
    fragment.stripPrefix("#").split('&').toVector.filter(_.nonEmpty).flatMap(pair => entry(pair))

  private def entry(pair: String): Option[Entry] =
    pair.split("=", 2).toVector match
      case Vector(key, text) => decoded(key).zip(decoded(text)).map((key, text) => Entry(key = key, text = text))
      case _                 => None

  private def decoded(component: String): Option[String] =
    try Some(decodeURIComponent(component.replace('+', ' ')))
    catch case _: JavaScriptException => None
