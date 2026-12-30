package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.stored.StoredManifest
import util.database.Schema
import util.nonempty.NonEmptyVector
import util.storage.Content

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

import scala.annotation.tailrec
import scala.util.Try

object BundleEncoding extends Bundle.Codec:
  def withManifests(manifests: Bundle.Manifests): Bundle.Codec = new Bundle.Codec:
    def manifest(value: Bundle.Manifest): Vector[Byte] = encoded(
      readFromString[Json](Bundle.Payload.text(manifests.encoded(value)))
    )
    def manifest(bytes: Vector[Byte]): Either[Problems, Bundle.Manifest] = normalized(bytes).flatMap(manifests.decoded)
    def compatibility(manifest: Bundle.Manifest, server: Schema.Version): Vector[Problems] =
      BundleEncoding.compatibility(manifest, server)
    def stamped(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.Payload] =
      BundleEncoding.stamped(entry, payload, line)
    def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Unit] =
      BundleEncoding.checked(entry, payload, line)
    def corrected(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.Corrected] =
      BundleEncoding.corrected(entry, payload, line)
    def unkept(
        entry: Entry,
        read: Bundle.Payload,
        written: Bundle.Payload,
        line: Bundle.File.Lines
    ): Option[Bundle.Corrected.Unkept] = BundleEncoding.unkept(entry, read, written, line)
    def bytes(payload: Bundle.Payload): Vector[Byte] = BundleEncoding.bytes(payload)
    def sha256(bytes: Vector[Byte]): Bundle.Digest = BundleEncoding.sha256(bytes)
    def contentId(
        metadata: Bundle.Metadata,
        scope: Bundle.Scope,
        files: Vector[Bundle.File],
        blobs: Vector[Bundle.Blob]
    ): Id[Bundle] = BundleEncoding.contentId(metadata, scope, files, blobs)
    def blobPath(digest: Bundle.Digest): Entry.Name = BundleEncoding.blobPath(digest)
    def blobDigest(path: Entry.Name): Option[Bundle.Digest] = BundleEncoding.blobDigest(path)

  private def canonical(json: Json): Json = json.asObject match
    case Some(obj) =>
      Json.fromJsonObject(
        JsonObject(obj.fields.filterNot(_._2.isNull).sortBy(_._1).map((name, value) => name -> canonical(value)))
      )
    case None => json.asArray.fold(json)(values => Json.fromValues(values.map(canonical)))

  def manifest(manifest: Bundle.Manifest): Vector[Byte] =
    encoded(readFromString[Json](writeToString(StoredManifest.of(manifest))))

  private def encoded(json: Json): Vector[Byte] =
    val legacy = reference(json) { obj =>
      val missing = Vector("placesDigest", "periodsDigest").filter(name => obj(name).forall(_.isNull))
      JsonObject(obj.fields.filterNot(field => missing.contains(field._1)) ++ missing.map(_ -> Json.fromString("")))
    }
    (writeToString(canonical(legacy)) + "\n").getBytes(UTF_8).toVector

  def manifest(bytes: Vector[Byte]): Either[Problems, Bundle.Manifest] =
    normalized(bytes).flatMap { payload =>
      try Right(readFromString[StoredManifest](Bundle.Payload.text(payload)).model)
      catch case _: JsonReaderException => refused(Bundle.Refused.InvalidManifest)
    }

  private def normalized(bytes: Vector[Byte]): Either[Problems, Bundle.Payload] =
    try
      val json = readFromString[Json](Content.from(bytes.iterator).text)
      val normalized = reference(json) { obj =>
        JsonObject(
          obj.fields.filterNot((name, value) =>
            Set("placesDigest", "periodsDigest")(name) && value.asString.contains("")
          )
        )
      }
      Right(Bundle.Payload.read(writeToString(normalized)))
    catch case _: JsonReaderException => refused(Bundle.Refused.InvalidManifest)

  private def reference(json: Json)(transform: JsonObject => JsonObject): Json =
    json.asObject.fold(json) { root =>
      root("reference").flatMap(_.asObject).fold(json) { obj =>
        val replaced = Json.fromJsonObject(transform(obj))
        Json.fromJsonObject(JsonObject(root.fields.map { (name, value) =>
          name -> (if name == "reference" then replaced else value)
        }))
      }
    }

  def compatibility(manifest: Bundle.Manifest, server: Schema.Version): Vector[Problems] =
    Vector(
      Option.when(manifest.format != Bundle.Format.current)(
        NonEmptyVector.one(Bundle.Refused.UnknownFormat(manifest.format))
      ),
      Bundle.Version.compatible(manifest.formatVersion).left.toOption,
      (Text.schema(manifest.schemaVersion), Text.schema(server)) match
        case (None, _) => Some(NonEmptyVector.one(Bundle.Refused.InvalidSchema(manifest.schemaVersion)))
        case (Some(bundle), Some(current)) if bundle > current =>
          Some(NonEmptyVector.one(Bundle.Refused.NewerSchema(manifest.schemaVersion)))
        case _ => None
    ).flatten

  def stamped(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.Payload] =
    def kept(written: String): Bundle.Payload = if written == Bundle.Payload.text(payload) then payload
    else Bundle.Payload.read(written)
    parsed(entry.name, payload, line).flatMap { json =>
      if entry.record.isEmpty then Right(kept(writeToString(canonical(json))))
      else
        json.asObject.toRight(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line))).flatMap { obj =>
          envelope(obj)
            .map { _ =>
              val rev = revision(obj)
              kept(
                writeToString(
                  canonical(Json.fromJsonObject(obj.remove("rev").add("rev", Json.fromString(Hex.text(rev)))))
                )
              )
            }
            .left
            .map(_ => NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))
        }
    }

  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Unit] =
    parsed(entry.name, payload, line).flatMap { json =>
      if entry.record.isEmpty then Right(())
      else
        json.asObject.toRight(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line))).flatMap { obj =>
          envelope(obj).left.map(_ => NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line))).flatMap { _ =>
            if obj("rev").flatMap(_.asString).contains(Hex.text(revision(obj))) then Right(())
            else refused(Bundle.Refused.Checksum(entry.name))
          }
        }
    }

  def corrected(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.Corrected] =
    parsed(entry.name, payload, line).flatMap { json =>
      json.asObject.fold[Either[Problems, Bundle.Corrected]](Right(Bundle.Corrected(payload, Vector.empty))) { obj =>
        @tailrec def loop(
            rest: List[PeriodLocator.Found],
            current: JsonObject,
            changes: List[Bundle.Corrected.Change]
        ): Either[Problems, Bundle.Corrected] =
          rest match
            case found :: more =>
              found.bounds.verdict match
                case Bundle.Corrected.Bounds.Verdict.Kept      => loop(more, current, changes)
                case Bundle.Corrected.Bounds.Verdict.Unfixable =>
                  refused(Bundle.Refused.UncorrectableSpan(entry.name, line, found.field, found.bounds))
                case Bundle.Corrected.Bounds.Verdict.Fixed(after) =>
                  val change =
                    Bundle.Corrected.Change(entry.name, line, found.field, before = found.bounds, after = after)
                  loop(more, found.replaced(current, after), change :: changes)
            case Nil =>
              if changes.isEmpty then Right(Bundle.Corrected(payload, Vector.empty))
              else
                stamped(entry, Bundle.Payload.read(writeToString(Json.fromJsonObject(current))), line)
                  .map(Bundle.Corrected(_, changes.reverse.toVector))
        loop(PeriodLocator.periods(obj).toList, obj, Nil)
      }
    }

  def unkept(
      entry: Entry,
      read: Bundle.Payload,
      written: Bundle.Payload,
      line: Bundle.File.Lines
  ): Option[Bundle.Corrected.Unkept] =
    def lost(path: String, before: Json, after: Option[Json]): Vector[String] =
      (before.asObject, before.asArray) match
        case (Some(fields), _) =>
          fields.fields.toVector.flatMap { (name, value) =>
            val at = if path.isEmpty then name else s"$path.$name"
            lost(at, value, after.flatMap(_.asObject).flatMap(_(name)).filterNot(_.isNull))
          }
        case (None, Some(values)) =>
          val kept = after.flatMap(_.asArray).getOrElse(Vector.empty)
          values.toVector.zipWithIndex.flatMap((value, index) =>
            lost(s"$path[${index.toString}]", value, kept.lift(index))
          )
        case (None, None) => Vector(path).filter(_ => !before.isNull && after.isEmpty)
    try
      val fields = lost(
        "",
        readFromString[Json](Bundle.Payload.text(read)),
        Some(readFromString[Json](Bundle.Payload.text(written)))
      ).filterNot(path => path == "rev").map(Bundle.Corrected.Field.read)
      NonEmptyVector.from(fields).map(Bundle.Corrected.Unkept(entry.name, line, _))
    catch case _: JsonReaderException => None

  private object PeriodLocator:
    final case class Found(field: Bundle.Corrected.Field, bounds: Bundle.Corrected.Bounds, at: Found.At):
      def replaced(obj: JsonObject, after: Bundle.Corrected.Bounds): JsonObject = at match
        case Found.At.Top                  => obj.remove("period").add("period", written(after))
        case Found.At.Element(list, index) =>
          obj(list).flatMap(_.asArray).fold(obj) { elements =>
            obj
              .remove(list)
              .add(
                list,
                Json.fromValues(elements.zipWithIndex.map { (element, position) =>
                  if position != index then element
                  else
                    element.asObject
                      .fold(element)(inner => Json.fromJsonObject(inner.remove("period").add("period", written(after))))
                })
              )
          }

    object Found:
      enum At derives CanEqual:
        case Top
        case Element(list: String, index: Int)

    private val lists: Vector[String] = Vector("names", "relations", "types")

    def periods(obj: JsonObject): Vector[Found] =
      val top = obj("period").flatMap(bounds).map(found => Found(Bundle.Corrected.Field("period"), found, Found.At.Top))
      val nested = lists.flatMap { list =>
        obj(list).flatMap(_.asArray).toVector.flatMap(_.zipWithIndex).flatMap { (element, index) =>
          element.asObject
            .flatMap(_("period"))
            .flatMap(bounds)
            .map(found =>
              Found(
                Bundle.Corrected.Field.read(s"$list[${index.toString}].period"),
                found,
                Found.At.Element(list, index)
              )
            )
        }
      }
      top.toVector ++ nested

    private def bounds(json: Json): Option[Bundle.Corrected.Bounds] =
      json.asObject.filter(_.fields.forall((name, _) => name == "start" || name == "end")).flatMap { obj =>
        val start = year(obj("start"))
        val end = year(obj("end"))
        Option.when(start.forall(_.isDefined) && end.forall(_.isDefined))(
          Bundle.Corrected.Bounds(start = start.flatten, end = end.flatten)
        )
      }

    private def year(json: Option[Json]): Option[Option[Bundle.Corrected.Stated]] =
      json.filterNot(_.isNull).map(_.asNumber.flatMap(_.value.toLongOption).map(Bundle.Corrected.Stated.read))

    private def written(bounds: Bundle.Corrected.Bounds): Json =
      Json.fromJsonObject(
        JsonObject(
          bounds.start.map(year => "start" -> Json.fromLong(Bundle.Corrected.Stated.number(year))).toVector ++
            bounds.end.map(year => "end" -> Json.fromLong(Bundle.Corrected.Stated.number(year)))
        )
      )

  def contentId(
      metadata: Bundle.Metadata,
      scope: Bundle.Scope,
      files: Vector[Bundle.File],
      blobs: Vector[Bundle.Blob]
  ): Id[Bundle] =
    val hash = MessageDigest.getInstance("SHA-256")
    hash.update(("histmersion-bundle\n" + Identifier.text(metadata.instance.id) + "\n").getBytes(UTF_8))
    scope.since.foreach(time => hash.update(Moment.text(time).getBytes(UTF_8)))
    val parts = files.map(file => Text.entry(file.path) + " " + Hex.text(file.sha256)) ++
      blobs.map(blob => Hex.text(blob.sha256))
    parts.foreach(part => hash.update(("\n" + part).getBytes(UTF_8)))
    val hex = Hex.text(Hex.digest(hash.digest()))
    val variant = Character.forDigit((Character.digit(hex(16), 16) & 3) | 8, 16)
    Id.of[Bundle](
      UUID.fromString(
        hex.take(8) + "-" + hex.slice(8, 12) + "-8" + hex.slice(13, 16) + "-" + variant +
          hex.slice(17, 20) + "-" + hex.slice(20, 32)
      )
    )

  def bytes(payload: Bundle.Payload): Vector[Byte] = (Bundle.Payload.text(payload) + "\n").getBytes(UTF_8).toVector

  def sha256(bytes: Vector[Byte]): Bundle.Digest =
    val hash = MessageDigest.getInstance("SHA-256")
    feed(hash, bytes)
    Hex.digest(hash.digest())

  private[exchange] def feed(hash: MessageDigest, bytes: Vector[Byte]): Unit =
    val buffer = ByteBuffer.allocate(bytes.size)
    bytes.foreach(byte => buffer.put(byte))
    hash.update(buffer.flip())

  private[exchange] def feed(hash: MessageDigest, bytes: Bundle.Part): Unit =
    hash.update(Bundle.Part.buffer(bytes))

  def blobPath(digest: Bundle.Digest): Entry.Name = Text.blob(Hex.text(digest))

  def blobDigest(path: Entry.Name): Option[Bundle.Digest] = Text.blobDigest(path)

  private def parsed(entry: Entry.Name, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Json] =
    try
      val json = readFromString[Json](Bundle.Payload.text(payload))
      if json.asObject.nonEmpty then Right(json) else refused(Bundle.Refused.InvalidRecord(entry, line))
    catch case _: JsonReaderException => refused(Bundle.Refused.InvalidRecord(entry, line))

  private def envelope(obj: JsonObject): Either[Problems, Unit] =
    val uid = obj("uid").flatMap(_.asString).flatMap(value => Try(UUID.fromString(value)).toOption)
    val origin = obj("origin").flatMap(_.asString).flatMap(value => Try(UUID.fromString(value)).toOption)
    val updated = obj("updatedAt").flatMap(_.asString).flatMap(value => Try(Instant.parse(value)).toOption)
    if uid.nonEmpty && origin.nonEmpty && updated.nonEmpty then Right(()) else refused(Bundle.Refused.InvalidManifest)

  private def revision(obj: JsonObject): Bundle.Digest =
    val content = Json.fromJsonObject(
      JsonObject(obj.fields.filterNot(field => Set("rev", "updatedAt", "creator").contains(field._1)))
    )
    sha256(writeToString(canonical(content)).getBytes(UTF_8).toVector)

  private def refused[A](problem: Bundle.Refused): Either[Problems, A] = Left(NonEmptyVector.one(problem))

  private object Text extends Newtype[String, Pure]:
    def schema(version: Schema.Version): Option[Int] = unwrap(lift.carried(version)).trim.toIntOption
    def entry(entry: Entry.Name): String = unwrap(lift.carried(entry))
    def blob(hash: String): Entry.Name = Entry.Name.lift.carried(carry("blobs/sha256/" + hash.take(2) + "/" + hash))
    def blobDigest(path: Entry.Name): Option[Bundle.Digest] =
      val value = entry(path)
      val hash = value.takeRight(64)
      Bundle.Digest.lift.parsed(carry(hash)).toOption.filter(_ => blob(hash) == path)

  private object Moment extends Newtype[Instant, Pure]:
    def text(time: Bundle.Time): String = unwrap(lift.carried(time)).toString

  private object Hex extends Newtype[String, Pure]:
    def text(digest: Bundle.Digest): String = unwrap(lift.carried(digest))
    def digest(bytes: Array[Byte]): Bundle.Digest =
      val value = bytes.iterator.map(byte => f"${byte & 255}%02x").mkString
      Bundle.Digest.lift.parsed(carry(value)).fold(refusal => throw IllegalStateException(refusal.toString), identity)

  private object Identifier extends Newtype[UUID, Pure]:
    def text[E](id: Id[E]): String = unwrap(lift.carried(id)).toString
