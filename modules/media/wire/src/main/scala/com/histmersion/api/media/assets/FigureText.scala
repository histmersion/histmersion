package com.histmersion
package api.media.assets

import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure
import sttp.model.Uri

import java.util.regex.Matcher

type FigureText = FigureText.T

object FigureText extends Newtype[String, Pure]:
  private def images = """!\[([^\]]*)\]\(\s*<?([^)>\s]+)>?(\s+"[^"]*")?\s*\)""".r

  extension (text: FigureText)
    def absolute(source: Asset.Source, base: Iiif.PublicUrl): FigureText =
      val key = Uri.QuerySegmentEncoding.All(source.shown).replace("+", "%20")
      val prefix = s"${base.shown.trim.stripSuffix("/")}/source/$key/assets/"
      carry(
        images.replaceAllIn(
          unwrap(text),
          found =>
            val target = Option(found.group(2)).mkString
            val destination = if target.startsWith("assets/") then prefix + target.drop("assets/".length) else target
            Matcher.quoteReplacement(
              s"![${Option(found.group(1)).mkString}]($destination${Option(found.group(3)).mkString})"
            )
        )
      )
