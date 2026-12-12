package com.histmersion
package util.basemap

import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

import scala.collection.mutable.ArrayBuffer

private[basemap] object VectorTiles:
  type Spec = Basemap.Tile.Layers
  val Spec: Basemap.Tile.Layers.type = Basemap.Tile.Layers
  type Keys = Basemap.Tile.Keys
  val Keys: Basemap.Tile.Keys.type = Basemap.Tile.Keys

  type Number = Number.T
  object Number extends Newtype[Int, Pure]:
    private[basemap] def lifted(value: Int): Number = carry(value)
    private[basemap] def rawOf(value: Number): Int = unwrap(value)

  type Wire = Wire.T
  object Wire extends Newtype[Int, Pure]:
    private[basemap] def lifted(value: Int): Wire = carry(value)
    private[basemap] def rawOf(value: Wire): Int = unwrap(value)

  final private case class Field(number: Number, wire: Wire, payload: Vector[Byte], encoded: Vector[Byte])
  final private case class Rule(geometries: Set[Int], kinds: Set[String], excluded: Set[String] = Set.empty)

  private def broken[A](message: String): Either[Problems, A] =
    Left(
      NonEmptyVector.one(
        Basemap.Problem.UnreadablePath(at = Basemap.Text.lifted("layers"), damage = Basemap.Text.lifted(message))
      )
    )

  private def varint(bytes: Vector[Byte], start: Int): Option[(Long, Int)] =
    var at = start
    var shift = 0
    var value = 0L
    var ended = false
    while at < bytes.size && shift < 64 && !ended do
      val next = bytes(at) & 0xff
      value |= (next & 0x7fL) << shift
      at += 1
      shift += 7
      ended = (next & 0x80) == 0
    Option.when(ended)(value -> at)

  private def fields(bytes: Vector[Byte]): Either[Problems, Vector[Field]] =
    val result = Vector.newBuilder[Field]
    var at = 0
    var valid = true
    while at < bytes.size && valid do
      val start = at
      varint(bytes, at) match
        case None              => valid = false
        case Some((tag, next)) =>
          val number = (tag >>> 3).toInt
          val wire = (tag & 7L).toInt
          val bounds = wire match
            case 0 => varint(bytes, next).map((_, end) => next -> end)
            case 1 => Some(next -> (next + 8))
            case 5 => Some(next -> (next + 4))
            case 2 =>
              varint(bytes, next)
                .filter((size, from) => size >= 0L && size <= bytes.size.toLong - from.toLong)
                .map((size, from) => from -> (from + size.toInt))
            case _ => None
          bounds match
            case Some((from, end)) if number > 0 && end <= bytes.size =>
              result += Field(
                number = Number.lifted(number),
                wire = Wire.lifted(wire),
                payload = bytes.slice(from, end),
                encoded = bytes.slice(start, end)
              )
              at = end
            case _ => valid = false
    if valid then Right(result.result()) else broken("malformed vector tile")

  private def text(bytes: Vector[Byte]): String =
    val output = ByteArrayOutputStream()
    bytes.foreach(byte => output.write(byte.toInt))
    output.toString(StandardCharsets.UTF_8)

  private def encode(value: Long): Vector[Byte] =
    val out = ArrayBuffer.empty[Byte]
    var left = value
    while (left & ~0x7fL) != 0L do
      out += ((left & 0x7fL) | 0x80L).toByte
      left >>>= 7
    out += left.toByte
    out.toVector

  private def field(number: Int, bytes: Vector[Byte]): Vector[Byte] =
    encode((number.toLong << 3) | 2L) ++ encode(bytes.size.toLong) ++ bytes

  private def packed(bytes: Vector[Byte]): Either[Problems, Vector[Int]] =
    val out = Vector.newBuilder[Int]
    var at = 0
    var valid = true
    while at < bytes.size && valid do
      varint(bytes, at) match
        case Some((value, end)) if value >= 0L && value <= Int.MaxValue.toLong =>
          out += value.toInt
          at = end
        case _ => valid = false
    if valid then Right(out.result()) else broken("malformed vector tile tags")

  private def rules(spec: Spec, zoom: PmTiles.Zoom): Either[Problems, Map[String, Rule]] =
    Spec
      .rawOf(spec)
      .split(',')
      .toVector
      .map(_.trim)
      .filter(_.nonEmpty)
      .foldLeft[Either[Problems, Map[String, Rule]]](Right(Map.empty)) { (done, item) =>
        done.flatMap { held =>
          val gated = item.split('@').toVector
          val active = gated match
            case Vector(selection)       => Right(Some(selection))
            case Vector(selection, gate) =>
              gate.toIntOption.map(from => Option.when(PmTiles.Zoom.rawOf(zoom) >= from)(selection)).toRight(())
            case _ => Left(())
          active match
            case Left(_)                => broken("invalid vector layer zoom gate")
            case Right(None)            => Right(held)
            case Right(Some(selection)) =>
              val parts = selection.split('~').toVector
              val shape = parts.headOption.fold(Vector.empty[String])(_.split(':').toVector)
              val kinds = parts.lift(1).map(_.split('|').toSet).getOrElse(Set.empty)
              val geoms = shape
                .lift(1)
                .map(_.toSet.map { case 'p' => 1; case 'l' => 2; case 'a' => 3; case _ => 0 })
                .getOrElse(Set.empty)
              shape.headOption.filter(_.nonEmpty) match
                case Some(layer)
                    if !(parts.size > 2 || shape.size > 2 || geoms.contains(0) || shape.lift(1).contains("") ||
                      parts.lift(1).contains("") || !kinds.forall(_.matches("[A-Za-z0-9_:.-]+"))) =>
                  val next = Rule(geoms, kinds = kinds)
                  val merged = held
                    .get(layer)
                    .fold(next)(previous =>
                      Rule(
                        if previous.geometries.isEmpty || next.geometries.isEmpty then Set.empty
                        else previous.geometries ++ next.geometries,
                        kinds =
                          if previous.kinds.isEmpty || next.kinds.isEmpty then Set.empty
                          else previous.kinds ++ next.kinds
                      )
                    )
                  Right(held.updated(layer, merged))
                case _ => broken("invalid vector layer selection")
        }
      }

  def validate(spec: Spec, zoom: PmTiles.Zoom): Either[Problems, Unit] = rules(spec, zoom).map(_ => ())

  def subset(bytes: Vector[Byte], spec: Spec, keys: Option[Keys], zoom: PmTiles.Zoom): Either[Problems, Vector[Byte]] =
    val raw = if PmTiles.isGzip(bytes) then PmTiles.gunzip(bytes).left.map(NonEmptyVector.one(_)) else Right(bytes)
    val wanted = keys.map(value => Keys.rawOf(value).split(',').map(_.trim).filter(_.nonEmpty).toSet).filter(_.nonEmpty)
    for
      selected <- rules(spec, zoom)
      plain <- raw
      layers <- fields(plain)
      filtered <- layers
        .filter(f => Number.rawOf(f.number) == 3 && Wire.rawOf(f.wire) == 2)
        .foldLeft[Either[Problems, Vector[Byte]]](Right(Vector.empty)) { (done, layer) =>
          done.flatMap { held =>
            fields(layer.payload).flatMap { fs =>
              val name =
                fs.find(f => Number.rawOf(f.number) == 1 && Wire.rawOf(f.wire) == 2).fold("")(f => text(f.payload))
              selected.get(name) match
                case None                                                                          => Right(held)
                case Some(rule) if rule.geometries.isEmpty && rule.kinds.isEmpty && wanted.isEmpty =>
                  Right(held ++ layer.encoded)
                case Some(rule) =>
                  thin(fs, rule, wanted)
                    .map(output => held ++ output.map(value => field(3, value)).getOrElse(Vector.empty))
            }
          }
        }
    yield if filtered.isEmpty then filtered else PmTiles.gzip(filtered)

  private def dropRules(spec: Basemap.VectorDrop): Either[Problems, Map[String, Option[Rule]]] =
    Basemap.VectorDrop
      .rawOf(spec)
      .split(';')
      .toVector
      .map(_.trim)
      .filter(_.nonEmpty)
      .foldLeft[Either[Problems, Map[String, Option[Rule]]]](Right(Map.empty)) { (done, part) =>
        done.flatMap { held =>
          part.split("\\s+").toVector match
            case layer +: kinds =>
              val spare = kinds.filter(_.startsWith("+")).map(_.drop(1)).filter(_.nonEmpty).toSet
              val excluded = kinds.filterNot(_.startsWith("+")).toSet
              if held.contains(layer) then broken("a vector drop layer is repeated")
              else if spare.nonEmpty && excluded.nonEmpty then broken("a vector drop rule cannot mix kind and +kind")
              else
                Right(
                  held.updated(layer, Option.when(kinds.nonEmpty)(Rule(Set.empty, kinds = spare, excluded = excluded)))
                )
            case _ => broken("a vector drop rule names no layer")
        }
      }

  def dropped(spec: Basemap.VectorDrop): Either[Problems, Vector[Basemap.Text]] =
    dropRules(spec).map(_.collect { case (name, None) => name }.toVector.sorted.map(Basemap.Text.lifted))

  def validateDrop(spec: Basemap.VectorDrop): Either[Problems, Unit] = dropRules(spec).map(_ => ())

  def drop(
      bytes: Vector[Byte],
      compression: PmTiles.Compression,
      spec: Basemap.VectorDrop
  ): Either[Problems, Vector[Byte]] =
    dropRules(spec).flatMap { selected =>
      val raw = if compression == PmTiles.Compression.Gzip || PmTiles.isGzip(bytes) then
        PmTiles.gunzip(bytes).left.map(NonEmptyVector.one(_))
      else Right(bytes)
      raw.flatMap(fields).flatMap { layers =>
        val output = Vector.newBuilder[Byte]
        val pending = layers.iterator.filter(f => Number.rawOf(f.number) == 3 && Wire.rawOf(f.wire) == 2)
        var answer: Either[Problems, Unit] = Right(())
        while pending.hasNext && answer.isRight do
          val layer = pending.next()
          answer = fields(layer.payload).flatMap { fs =>
            val name = fs
              .find(f => Number.rawOf(f.number) == 1 && Wire.rawOf(f.wire) == 2)
              .fold("")(f => text(f.payload))
            val kept = selected.get(name) match
              case None             => Right(layer.encoded)
              case Some(None)       => Right(Vector.empty)
              case Some(Some(rule)) =>
                thin(fs, rule, None).map(_.map(value => field(3, value)).getOrElse(Vector.empty))
            kept.map { bytes =>
              output ++= bytes
              ()
            }
          }
        answer.map { _ =>
          val bytes: Vector[Byte] = output.result()
          if bytes.isEmpty then bytes
          else if compression == PmTiles.Compression.Gzip then PmTiles.gzip(bytes)
          else bytes
        }
      }
    }

  private def thin(fs: Vector[Field], rule: Rule, wanted: Option[Set[String]]): Either[Problems, Option[Vector[Byte]]] =
    val keys = fs.filter(f => Number.rawOf(f.number) == 3 && Wire.rawOf(f.wire) == 2).map(f => text(f.payload))
    val values = fs.filter(f => Number.rawOf(f.number) == 4 && Wire.rawOf(f.wire) == 2)
    val kindKey = keys.indexOf("kind")
    val names = values.map(value =>
      fields(value.payload).toOption
        .flatMap(_.find(f => Number.rawOf(f.number) == 1 && Wire.rawOf(f.wire) == 2))
        .map(f => text(f.payload))
    )
    val features = fs.filter(f => Number.rawOf(f.number) == 2 && Wire.rawOf(f.wire) == 2)
    val kept = features.foldLeft[Either[Problems, Vector[(Field, Vector[Field], Vector[Int])]]](Right(Vector.empty)) {
      (done, feature) =>
        for
          held <- done
          parts <- fields(feature.payload)
          tags <- parts
            .find(f => Number.rawOf(f.number) == 2 && Wire.rawOf(f.wire) == 2)
            .fold[Either[Problems, Vector[Int]]](Right(Vector.empty))(f => packed(f.payload))
          result <-
            if tags.size % 2 != 0 || tags.grouped(2).exists(pair => pair(0) >= keys.size || pair(1) >= values.size) then
              broken("vector tile tags refer outside the dictionaries")
            else
              val kind = tags.grouped(2).find(pair => pair(0) == kindKey).flatMap(pair => names.lift(pair(1)).flatten)
              val geom = parts
                .find(f => Number.rawOf(f.number) == 3 && Wire.rawOf(f.wire) == 0)
                .flatMap(f => varint(f.payload, 0).map(_._1.toInt))
                .getOrElse(0)
              Right(
                if (rule.kinds.isEmpty || kind.exists(rule.kinds.contains)) &&
                  kind.forall(value => !rule.excluded.contains(value)) &&
                  (rule.geometries.isEmpty || rule.geometries.contains(geom))
                then held :+ (feature, parts, tags)
                else held
              )
        yield result
    }
    kept.map { surviving =>
      if surviving.isEmpty then None
      else
        wanted match
          case None =>
            val keep = surviving.map(_._1).toSet
            Some(
              fs.filter(f => Number.rawOf(f.number) != 2 || Wire.rawOf(f.wire) != 2 || keep.contains(f))
                .flatMap(_.encoded)
            )
          case Some(properties) =>
            val keyMap = keys.indices.filter(index => properties.contains(keys(index))).zipWithIndex.toMap
            val usedValues =
              surviving.flatMap(_._3.grouped(2).filter(pair => keyMap.contains(pair(0))).map(_(1))).distinct
            val valueMap = usedValues.zipWithIndex.toMap
            val replaced = surviving.map { (original, parts, tags) =>
              val selected = tags
                .grouped(2)
                .filter(pair => keyMap.contains(pair(0)))
                .toVector
                .flatMap(pair => encode(keyMap(pair(0)).toLong) ++ encode(valueMap(pair(1)).toLong))
              original -> field(
                2,
                parts.flatMap(f =>
                  if Number.rawOf(f.number) == 2 && Wire.rawOf(f.wire) == 2 then
                    Option.when(selected.nonEmpty)(field(2, selected)).getOrElse(Vector.empty)
                  else f.encoded
                )
              )
            }.toMap
            val content = fs.flatMap { f =>
              if Number.rawOf(f.number) == 2 && Wire.rawOf(f.wire) == 2 then replaced.getOrElse(f, Vector.empty)
              else if (Number.rawOf(f.number) == 3 || Number.rawOf(f.number) == 4) && Wire.rawOf(f.wire) == 2 then
                Vector.empty
              else f.encoded
            }
            Some(
              content ++ keyMap.toVector
                .sortBy(_._2)
                .flatMap((old, _) => field(3, keys(old).getBytes(StandardCharsets.UTF_8).toVector)) ++ usedValues
                .flatMap(old => values(old).encoded)
            )
    }
