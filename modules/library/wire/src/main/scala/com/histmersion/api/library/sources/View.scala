package com.histmersion
package api.library.sources

import api.library.findings.Finding
import kernel.Newtype
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

enum View:
  case Whole(shown: Source.Shown, tail: View.Tail, mentions: Vector[View.Mention])
  case Summary(source: Source.Detail)
  case Findings(findings: Vector[Finding])
  case Notes(notes: Option[Source.Notes])
  case Contents(entries: Vector[View.Entry])
  case Excerpt(slice: View.Slice)

object View:
  enum Section derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("summary") case Summary
    @named("findings") case Findings
    @named("notes") case Notes
    @named("toc") case Toc
    @named("body") case Body
    @named("all") case All

  type FullText = FullText.T
  object FullText extends Newtype[Boolean, Pure]

  type Heading = Heading.T
  object Heading extends Newtype[String, Pure]

  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]

  type Length = Length.T
  object Length extends Newtype[Int, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Slug = Slug.T
  object Slug extends Newtype[String, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  enum Tail:
    case Bare
    case Scan(text: Option[Text])
    case Sliced(slice: Slice)

  final case class Slice(text: Text, next: Offset, more: Option[Length])

  final case class Entry(heading: Heading, ord: Count, chars: Count)

  final case class Mention(slug: Slug, title: Option[Title])
