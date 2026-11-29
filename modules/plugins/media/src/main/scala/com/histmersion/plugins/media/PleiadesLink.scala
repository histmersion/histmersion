package com.histmersion
package plugins.media

import io.github.iltotore.iron.constraint.any.Pure

import PleiadesLink.Untaken
import com.histmersion.lint.{tolerated, LintRule}

final case class PleiadesLink(
    url: PleiadesLink.Url,
    citation: PleiadesLink.Citation,
    file: Either[Untaken, Commons.File.Title]
)

object PleiadesLink:
  type Url = Url.T
  object Url extends Newtype[String, Pure]
  type Citation = Citation.T
  object Citation extends Newtype[String, Pure]

  type Host = Host.T
  object Host extends Newtype[String, Pure]

  enum Untaken:
    case OnFlickr

    case Category

    case UnreadableCommonsUrl

    case Elsewhere(host: Host)

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def words: String = this match
      case OnFlickr             => "on Flickr (its API needs a key)"
      case Category             => "a Commons category, not a file"
      case UnreadableCommonsUrl => "an unreadable Commons file URL"
      case Elsewhere(host)      =>
        s"a picture on ${if s"$host".isEmpty then "another site" else s"$host"} (no documented keyless licence API)"
