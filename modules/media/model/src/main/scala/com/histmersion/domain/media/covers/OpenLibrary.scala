package com.histmersion
package domain.media.covers

import domain.kernel.problem.Problems
import domain.media.assets.{Asset, Bytes, Mime, Name, ProviderAsset}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale

import scala.caps.SharedCapability

object OpenLibrary:
  final case class Settings(images: BaseUrl, pages: BaseUrl, size: Size, thumbSize: Size)

  trait Fetch extends SharedCapability:
    def picture(key: CoverChoice.Key): Either[Problems, Download]

  enum Download:
    case Picture(value: ProviderAsset)
    case Skipped(reason: Reason)

  enum Reason derives CanEqual:
    case NoKey, Missing, DownloadLimit
    case Oversized(size: Bytes.Size)
    case NotImage(mime: Mime)

  type BaseUrl = BaseUrl.T
  object BaseUrl extends Newtype[String, Pure]:
    def cover(base: BaseUrl, key: CoverChoice.Key, size: Size): Asset.Url =
      Asset.Url.lift.carried(
        carry(
          s"${unwrap(base).stripSuffix("/")}/b/${Key.kind(key)}/${URLEncoder.encode(Key.id(key), UTF_8)}-${Size.letter(size)}.jpg?default=false"
        )
      )

    def page(base: BaseUrl, key: CoverChoice.Key): Asset.Url =
      val root = unwrap(base).stripSuffix("/")
      val address = key match
        case CoverChoice.Key.Isbn(_) => s"$root/isbn/${Key.id(key)}"
        case CoverChoice.Key.Oclc(_) => s"$root/search?q=oclc%3A${URLEncoder.encode(Key.id(key), UTF_8)}"
      Asset.Url.lift.carried(carry(address))

  type Size = Size.T
  object Size extends Newtype[String, Pure]:
    private[OpenLibrary] def letter(size: Size): String = unwrap(size).trim.toUpperCase(Locale.ROOT).take(1)

  object Key:
    def stored(key: CoverChoice.Key): Asset.Key = Asset.Key.lift.carried(Text.of(s"${kind(key)}:${id(key)}"))
    def property(key: CoverChoice.Key): Text = Text.of(kind(key))
    def name(key: CoverChoice.Key): Name = Name.lift.carried(Text.of(s"cover-${kind(key)}-${id(key)}.jpg"))
    private[OpenLibrary] def kind(key: CoverChoice.Key): String = key match
      case CoverChoice.Key.Isbn(_) => "isbn"
      case CoverChoice.Key.Oclc(_) => "oclc"
    private[OpenLibrary] def id(key: CoverChoice.Key): String = key match
      case CoverChoice.Key.Isbn(value) => Text.read(Text.lift.carried(value))
      case CoverChoice.Key.Oclc(value) => Text.read(Text.lift.carried(value))

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[OpenLibrary] def of(text: String): Text = carry(text)
    private[OpenLibrary] def read(text: Text): String = unwrap(text)

  def original(settings: Settings, key: CoverChoice.Key): Asset.Url =
    Asset.Url.lift.carried(
      Text.of(
        Text
          .read(Text.lift.carried(BaseUrl.cover(settings.images, key, settings.size)))
          .stripSuffix("?default=false")
      )
    )
