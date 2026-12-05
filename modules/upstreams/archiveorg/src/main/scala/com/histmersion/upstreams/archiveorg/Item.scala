package com.histmersion.upstreams.archiveorg

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromArray, JsonReaderException}
import com.histmersion.plugin.api.{Http, Plugin}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import java.util.Locale

final case class Item(identifier: Item.Identifier, access: Item.Access, files: Vector[Item.File]):
  def preferred: Option[Item.File] =
    val epubs = files.filter(_.extension == Item.File.Extension("epub"))
    val textPdfs = files.filter(_.isTextPdf)
    val pdfs = files.filter(file => file.extension == Item.File.Extension("pdf") && !file.isTextPdf)
    (epubs ++ textPdfs ++ pdfs).headOption

object Item:
  type Identifier = Identifier.T
  object Identifier extends Plugin.Value[String]

  enum Access derives CanEqual:
    case Open, LendingOnly

  final case class File(name: File.Name, extension: File.Extension):
    private[Item] def isTextPdf: Boolean = name.plain.toLowerCase(Locale.ROOT).endsWith("_text.pdf")

  object File:
    type Name = Name.T
    object Name extends Plugin.Value[String]

    type Extension = Extension.T
    object Extension extends Plugin.Value[String]

    def named(name: Name): File =
      File(name, Extension.of(name.plain.toLowerCase(Locale.ROOT).split('.').lastOption.getOrElse(name.plain)))

  def read(identifier: Identifier, body: Http.Answer.Body): Either[Plugin.Failure, Item] =
    parsed(body).flatMap(_.asObject).toRight(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)).map { document =>
      val metadata = document("metadata").flatMap(_.asObject)
      val restricted =
        metadata.flatMap(_("access-restricted-item")).flatMap(_.asString).exists(_.equalsIgnoreCase("true"))
      val dark = document("is_dark").flatMap(_.asBoolean).contains(true)
      Item(
        identifier,
        if restricted || dark then Access.LendingOnly else Access.Open,
        document("files").flatMap(_.asArray).getOrElse(Vector.empty).flatMap(copyOf)
      )
    }

  private def copyOf(entry: Json): Option[File] =
    entry.asObject
      .flatMap(_("name"))
      .flatMap(_.asString)
      .map(name => File.named(File.Name.of(name)))
      .filter(file => file.extension == File.Extension("pdf") || file.extension == File.Extension("epub"))

  private def parsed(body: Http.Answer.Body): Option[Json] =
    try Some(readFromArray[Json](IArray.genericWrapArray(body.plain).toArray))
    catch case _: JsonReaderException => None
