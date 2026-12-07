package com.histmersion.domain.catalogue.gazetteer

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.http.{Http, Request, Status, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.plugins.Grants
import com.histmersion.util.storage.{Files, Key}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import java.security.MessageDigest
import scala.caps.SharedCapability

final class StorageGazetteerFiles(
    manifestKey: Gazetteer.Files.Name,
    folder: Files^,
    extracts: Files^,
    drop: Files^,
    seed: Files^,
    http: Http^,
    grants: Grants
) extends Gazetteer.Files,
      SharedCapability:
  private def one(problem: GazetteerService.Problem): Problems = NonEmptyVector.one(problem)

  private def text(damage: String): GazetteerService.Problem.Text = GazetteerService.Problem.Text.lifted(damage)

  private def whereOf(files: Files, name: String): Gazetteer.Files.Where =
    Gazetteer.Files.Where.lifted(s"${files.location.productPrefix}/$name")

  private def keyOf(name: String, at: Gazetteer.Files.Where): Either[Problems, Key] =
    Key.lift
      .parsed(Gazetteer.Files.Name.lifted(name))
      .left
      .map(refusal => one(GazetteerService.Problem.UnreadablePath(at, text(refusal.toString))))

  private def sha256(bytes: IArray[Byte]): Gazetteer.Extract.Sha256 =
    val md = MessageDigest.getInstance("SHA-256")
    bytes.foreach(byte => md.update(byte))
    val digest = md.digest()
    Gazetteer.Extract.Sha256.lifted(digest.map(b => f"${b & 0xff}%02x").mkString)

  private def manifestName: String = Gazetteer.Files.Name.rawOf(manifestKey)

  def manifestAt: Gazetteer.Files.Where = whereOf(folder, manifestName)

  def extractsWhere: Gazetteer.Files.Where = whereOf(extracts, "")

  def dropWhere: Gazetteer.Files.Where = whereOf(drop, "")

  def seedWhere: Gazetteer.Files.Where = whereOf(seed, "")

  def manifest: Either[Problems, Gazetteer.Manifest] =
    for
      key <- keyOf(manifestName, manifestAt)
      content <- folder.read(key)
      parsed <- readManifest(content.text)
    yield parsed

  private def malformed(damage: String): Either[Problems, Nothing] =
    Left(one(GazetteerService.Problem.MalformedManifest(manifestAt, text(damage))))

  private def readManifest(document: String): Either[Problems, Gazetteer.Manifest] =
    try
      readFromString[Json](document).asObject.flatMap(_("extracts")).flatMap(_.asArray) match
        case None        => malformed("no \"extracts\" array at the top level")
        case Some(items) =>
          items
            .foldLeft(Right(Vector.empty): Either[Problems, Vector[Gazetteer.Extract]]) { (acc, item) =>
              acc.flatMap(found => readExtract(item).map(found :+ _))
            }
            .map(Gazetteer.Manifest.apply)
    catch case _: JsonReaderException => malformed("not a JSON document")

  private def field(obj: Json, name: String): Option[Json] = obj.asObject.flatMap(_(name))

  private def textField(obj: Json, name: String): Option[String] = field(obj, name).flatMap(_.asString)

  private def longField(obj: Json, name: String): Option[Long] =
    field(obj, name).flatMap(_.asNumber).flatMap(number => number.value.toLongOption)

  private def readExtract(item: Json): Either[Problems, Gazetteer.Extract] =
    def missing(name: String): Problems =
      one(GazetteerService.Problem.MalformedManifest(manifestAt, text(s"an extract is missing \"$name\"")))
    for
      name <- textField(item, "name").toRight(missing("name"))
      file <- textField(item, "file").toRight(missing("file"))
      sha <- textField(item, "sha256").toRight(missing("sha256"))
      bytes <- longField(item, "bytes").toRight(missing("bytes"))
      features <- longField(item, "features").toRight(missing("features"))
      version <- textField(item, "version").toRight(missing("version"))
      title <- textField(item, "title").toRight(missing("title"))
      licence <- textField(item, "licence").toRight(missing("licence"))
    yield Gazetteer.Extract(
      name = Gazetteer.Extract.Name.lifted(name),
      file = Gazetteer.Extract.File.lifted(file),
      sha256 = Gazetteer.Extract.Sha256.lifted(sha),
      bytes = Gazetteer.Extract.Bytes.lifted(bytes),
      features = Gazetteer.Extract.Features.lifted(features),
      version = Gazetteer.Extract.Version.lifted(version),
      title = Gazetteer.Extract.Title.lifted(title),
      licence = Gazetteer.Extract.Licence.lifted(licence),
      attribution = textField(item, "attribution").map(Gazetteer.Extract.Attribution.lifted),
      url = textField(item, "url").map(Gazetteer.Extract.Url.lifted)
    )

  def extractAt(file: Gazetteer.Extract.File): Option[Gazetteer.Files.Where] =
    val name = Gazetteer.Extract.File.rawOf(file)
    Key.lift
      .parsed(Gazetteer.Files.Name.lifted(name))
      .toOption
      .filter(extracts.exists)
      .map(_ => whereOf(extracts, name))

  def extractExpectedWhere(file: Gazetteer.Extract.File): Gazetteer.Files.Where =
    whereOf(extracts, Gazetteer.Extract.File.rawOf(file))

  def extractBytes(file: Gazetteer.Extract.File): Either[Problems, Option[Gazetteer.Files.Blob]] =
    val name = Gazetteer.Extract.File.rawOf(file)
    val at = whereOf(extracts, name)
    keyOf(name, at).flatMap { key =>
      if !extracts.exists(key) then Right(None)
      else
        extracts.read(key).map { content =>
          Some(
            Gazetteer.Files.Blob(
              bytes = content.toBytes.toVector,
              sha256 = sha256(content.toBytes),
              size = Gazetteer.Count.lifted(content.size)
            )
          )
        }
    }

  def fetchExtract(url: Gazetteer.Extract.Url, file: Gazetteer.Extract.File): Either[Problems, Unit] =
    val target = Url.lift.rewrapped(url)
    val at = extractExpectedWhere(file)
    if grants.reaches(target) != Url.Coverage.Within then Left(one(GazetteerService.Problem.FetchRefused(url, at)))
    else
      for
        key <- keyOf(Gazetteer.Extract.File.rawOf(file), at)
        response <- http.send(Request.get(target))
        _ <-
          if response.status.family == Status.Family.Success then Right(())
          else
            Left(
              one(GazetteerService.Problem.FetchFailed(url, at, text(s"HTTP ${response.status.family.productPrefix}")))
            )
        written <- extracts.write(key, response.body)
      yield written

  def dropFiles: Either[Problems, Vector[Gazetteer.Files.DroppedFile]] =
    drop.list(Key.Root).flatMap { keys =>
      keys
        .filter(key => key != Key.Root)
        .foldLeft(Right(Vector.empty): Either[Problems, Vector[Gazetteer.Files.DroppedFile]]) { (acc, key) =>
          val name = Gazetteer.Files.Name.rawOf(Gazetteer.Files.Name.lift.carried(key))
          acc.flatMap { found =>
            drop.read(key).map { content =>
              found :+ Gazetteer.Files.DroppedFile(
                name = Gazetteer.Files.Name.lifted(name),
                where = whereOf(drop, name),
                blob = Gazetteer.Files.Blob(
                  bytes = content.toBytes.toVector,
                  sha256 = sha256(content.toBytes),
                  size = Gazetteer.Count.lifted(content.size)
                )
              )
            }
          }
        }
    }

  def seedEntries: Either[Problems, Vector[Gazetteer.Files.SeedEntry]] =
    def walk(prefix: Key): Either[Problems, Vector[Gazetteer.Files.SeedEntry]] =
      seed.list(prefix).flatMap { keys =>
        keys.foldLeft(Right(Vector.empty): Either[Problems, Vector[Gazetteer.Files.SeedEntry]]) { (acc, key) =>
          val relative = Gazetteer.Files.Relative.rawOf(Gazetteer.Files.Relative.lift.carried(key))
          seed.list(key) match
            case Right(children) if children.nonEmpty =>
              acc.flatMap(found => walk(key).map(inner => found ++ inner)).map { found =>
                found :+ Gazetteer.Files.SeedEntry(
                  relative = Gazetteer.Files.Relative.lifted(relative),
                  directory = Gazetteer.Files.SeedEntry.Directory.lifted(raw = true)
                )
              }
            case _ =>
              acc.map { found =>
                found :+ Gazetteer.Files.SeedEntry(
                  relative = Gazetteer.Files.Relative.lifted(relative),
                  directory = Gazetteer.Files.SeedEntry.Directory.lifted(raw = false)
                )
              }
        }
      }
    walk(Key.Root)

  def seedBytes(relative: Gazetteer.Files.Relative): Either[Problems, Gazetteer.Files.Blob] =
    val name = Gazetteer.Files.Relative.rawOf(relative)
    val at = whereOf(seed, name)
    for
      key <- keyOf(name, at)
      content <- seed.read(key)
    yield Gazetteer.Files.Blob(
      bytes = content.toBytes.toVector,
      sha256 = sha256(content.toBytes),
      size = Gazetteer.Count.lifted(content.size)
    )
