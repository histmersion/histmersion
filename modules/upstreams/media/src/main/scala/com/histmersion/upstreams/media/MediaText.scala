package com.histmersion
package upstreams.media

import plugin.api.{Plugin, Text}

import java.util.regex.Matcher

import scala.language.experimental.safe

object MediaText:
  type Limit = Limit.T
  object Limit extends Plugin.Value[Int]
  type Plain = Plain.T
  object Plain extends Plugin.Value[String]
  type Filename = Filename.T
  object Filename extends Plugin.Value[String]

  type Html = Html.T
  object Html extends Plugin.Value[String]:
    def plain(html: Html, limit: Limit): Plain =
      def decoded(text: String, hexadecimal: Boolean): String =
        val number = if hexadecimal then Some(Integer.parseInt(text, 16)) else text.toIntOption
        number
          .filter(code => code >= 0 && code <= 0x10ffff)
          .fold("")(code => String(Character.toChars(code)))
      val tags = "<[^>]*>".r.replaceAllIn(html.plain, " ")
      val named = Vector(
        "&amp;" -> "&",
        "&lt;" -> "<",
        "&gt;" -> ">",
        "&quot;" -> "\"",
        "&#39;" -> "'",
        "&apos;" -> "'",
        "&nbsp;" -> " "
      )
        .foldLeft(tags)((text, entity) => text.replace(entity._1, entity._2))
      val decimal = "&#([0-9]{1,7});".r.replaceAllIn(
        named,
        found => Matcher.quoteReplacement(decoded(Option(found.group(1)).getOrElse(""), hexadecimal = false))
      )
      val hexadecimal = "&#[xX]([0-9a-fA-F]{1,6});".r.replaceAllIn(
        decimal,
        found => Matcher.quoteReplacement(decoded(Option(found.group(1)).getOrElse(""), hexadecimal = true))
      )
      val text = hexadecimal.replaceAll("\\s+", " ").trim
      val max = limit.plain
      Plain.of(if text.length > max then text.take(max - 1).trim + "…" else text)

  type Url = Url.T
  object Url extends Plugin.Value[String]:
    def stripTracking(url: Url): Url =
      url.plain.split("\\?", 2).toVector match
        case Vector(base, query) =>
          val kept = query.split("&").filter(value => value.nonEmpty && !Text.lower(value).startsWith("utm_"))
          Url.of(if kept.isEmpty then base else base + "?" + kept.mkString("&"))
        case _ => url

  type Title = Title.T
  object Title extends Plugin.Value[String]:
    def safeName(title: Title): Filename =
      val name = title.plain.stripPrefix("File:").trim.replaceAll("[^A-Za-z0-9._-]+", "_").replaceAll("_+", "_")
      Filename.of(if name.isEmpty then "file" else name.take(180))
