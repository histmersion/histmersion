package com.histmersion
package api.library.collections

import api.kernel.time.Year
import api.library.Citekey
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object Archive:
  type Megabytes = Megabytes.T
  object Megabytes extends Newtype[Double, Pure]
  final case class File(name: Collection.Text, format: Option[Collection.Text], megabytes: Megabytes)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Item(
      identifier: Collection.Id,
      title: Option[Collection.Text],
      creator: Vector[Collection.Text],
      year: Option[Year],
      publisher: Option[Collection.Text],
      description: Option[Collection.Text],
      lendingOnly: Collection.Flag,
      files: Vector[File]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Search(count: Collection.Count, items: Vector[Item], query: Collection.Text)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Import(id: Collection.Id, citekey: Option[Citekey], format: Option[Collection.Text])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
