package com.histmersion
package api.media.assets

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.model.Uri

object Iiif:
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[Iiif] def of(value: String): Text = carry(value)

  type Dimension = Dimension.T
  object Dimension extends Newtype[Int, Pure]

  type PublicUrl = PublicUrl.T
  object PublicUrl extends Newtype[String, Pure]:
    def id(base: PublicUrl, source: Asset.Source, name: Asset.Name): Text =
      val citekey = Uri.QuerySegmentEncoding.All(source.shown).replace("+", "%20")
      val filename = Uri.QuerySegmentEncoding.All(name.shown).replace("+", "%20")
      Text.of(s"${unwrap(base).stripSuffix("/")}/iiif/$citekey/$filename")

  final case class Info(
      @named("@context") context: PublicUrl,
      id: Text,
      @named("type") kind: Text,
      protocol: PublicUrl,
      width: Dimension,
      height: Dimension,
      profile: Text,
      extraFormats: Vector[Text],
      extraQualities: Vector[Text],
      extraFeatures: Vector[Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Info:
    def of(id: Text, width: Dimension, height: Dimension, context: PublicUrl, protocol: PublicUrl): Info =
      Info(
        context = context,
        id = id,
        kind = Text("ImageService3"),
        protocol = protocol,
        width = width,
        height = height,
        profile = Text("level1"),
        extraFormats = Vector(Text("png")),
        extraQualities = Vector.empty,
        extraFeatures =
          Vector(Text("regionByPx"), Text("sizeByW"), Text("sizeByH"), Text("sizeByWh"), Text("sizeByForcedWh"))
      )
