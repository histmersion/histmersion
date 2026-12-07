package com.histmersion.domain.catalogue.gazetteer

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.kernel.time.Year
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale

import scala.util.matching.Regex

object GazetteerLoader:
  enum Problem extends KernelProblem derives CanEqual:
    case Unreadable(where: Problem.Where, damage: Problem.Damage)
    case Missing(field: Problem.Field, where: Problem.Where)
    case NotFeatures(where: Problem.Where)

    def outcome: Outcome = Outcome.Usage

  object Problem:
    type Where = Where.T
    object Where extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Where = carry(raw)
      private[gazetteer] def rawOf(value: Where.T): String = unwrap(value)

    type Damage = Damage.T
    object Damage extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Damage = carry(raw)
      private[gazetteer] def rawOf(value: Damage.T): String = unwrap(value)

    type Field = Field.T
    object Field extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Field = carry(raw)
      private[gazetteer] def rawOf(value: Field.T): String = unwrap(value)

  private def one(problem: Problem): Problems = NonEmptyVector.one(problem)

  private def parse(text: String): Either[Problem, Json] =
    try Right(readFromString[Json](text))
    catch
      case _: JsonReaderException =>
        Left(
          Problem.Unreadable(
            where = Problem.Where.lifted("the document"),
            damage = Problem.Damage.lifted("not valid JSON")
          )
        )

  private def written(json: Json): String = writeToString(json)(using jsonValueCodec)

  private def Circa: Regex = """^(?:c|ca|circa)\.?\s+""".r
  private def Bce: Regex = """(?:^|[^a-z])b\.?\s?c\.?(?:e\.?)?(?![a-z])""".r
  private def Ce: Regex = """(?:^|[^a-z])(?:a\.?\s?d\.?|c\.?\s?e\.?)(?![a-z])""".r
  private def Digits: Regex = """-?\d+""".r
  private def IsoDate: Regex = """^-?\d{1,6}-\d{2}""".r

  private[gazetteer] def parseYear(raw: String): Option[Year] =
    val t = Circa.replaceFirstIn(raw.trim.toLowerCase(Locale.ROOT), "")
    if t.isEmpty then None
    else
      val isIso = IsoDate.findFirstIn(t).isDefined
      val era =
        if Bce.findFirstIn(t).isDefined then -1
        else if Ce.findFirstIn(t).isDefined then 1
        else 0
      Digits.findFirstIn(t).flatMap(_.toLongOption).flatMap { n =>
        val y = if n < 0 then n else if era < 0 then -n else n
        if isIso then Gazetteer.YearLong.year(if y <= 0 then y - 1 else y)
        else Gazetteer.YearLong.year(y)
      }

  private def yearOf(j: Json): Option[Year] =
    j.asString.flatMap(parseYear).orElse(j.asNumber.flatMap(n => parseYear(n.value)))

  private def bound(j: Json, wide: String, narrow: String): Option[Year] =
    j.asObject match
      case None      => yearOf(j)
      case Some(obj) =>
        obj("in").flatMap(yearOf).orElse(obj(wide).flatMap(yearOf)).orElse(obj(narrow).flatMap(yearOf))

  private def spanOf(s: Option[Year], e: Option[Year]): Option[Place.Period] = (s, e) match
    case (Some(a), Some(b)) =>
      Some(
        if Gazetteer.YearLong.rawOf(a) <= Gazetteer.YearLong.rawOf(b) then Place.Period(start = s, end = e)
        else Place.Period(start = e, end = s)
      )
    case (None, None) => None
    case _            => Some(Place.Period(start = s, end = e))

  private[gazetteer] def parseWhen(j: Json): Option[Place.Period] =
    def span(o: JsonObject): Option[Place.Period] =
      spanOf(
        s = o("start").flatMap(bound(_, wide = "earliest", narrow = "latest")),
        e = o("end").flatMap(bound(_, wide = "latest", narrow = "earliest"))
      )
    j.asObject match
      case None      => yearOf(j).map(y => Place.Period(start = Some(y), end = Some(y)))
      case Some(obj) =>
        val spans = obj("timespans")
          .flatMap(_.asArray)
          .getOrElse(Vector.empty)
          .flatMap(_.asObject)
          .flatMap(span)
        (spans ++ span(obj).toVector) match
          case empty if empty.isEmpty => None
          case ps                     =>
            Some(
              Place.Period(
                start = (if ps.forall(_.start.isDefined) then Some(ps.flatMap(_.start).minBy(Gazetteer.YearLong.rawOf))
                         else None),
                end =
                  (if ps.forall(_.end.isDefined) then Some(ps.flatMap(_.end).maxBy(Gazetteer.YearLong.rawOf)) else None)
              )
            )

  private def str(o: JsonObject, keys: String*): Option[String] =
    keys.iterator.flatMap(k => o(k).flatMap(_.asString)).map(_.trim).find(_.nonEmpty)

  private def propertyPeriod(o: JsonObject): Option[Place.Period] =
    def fromPair(a: Option[Year], b: Option[Year]): Option[Place.Period] = spanOf(s = a, e = b)
    o("period")
      .flatMap { p =>
        p.asArray match
          case Some(v) if v.size >= 2 => fromPair(a = yearOf(v(0)), b = yearOf(v(1)))
          case Some(v) if v.size == 1 => yearOf(v(0)).map(y => Place.Period(start = Some(y), end = Some(y)))
          case _                      =>
            p.asString.filter(_.contains(",")) match
              case Some(s) =>
                val parts = s.split(",").map(_.trim).toVector
                fromPair(a = parts.headOption.flatMap(parseYear), b = parts.drop(1).headOption.flatMap(parseYear))
              case None => parseWhen(p)
      }
      .orElse(
        fromPair(
          a = o("periodStart")
            .flatMap(yearOf)
            .orElse(o("period_start").flatMap(yearOf))
            .orElse(o("start").flatMap(yearOf))
            .orElse(o("minDate").flatMap(yearOf)),
          b = o("periodEnd")
            .flatMap(yearOf)
            .orElse(o("period_end").flatMap(yearOf))
            .orElse(o("end").flatMap(yearOf))
            .orElse(o("maxDate").flatMap(yearOf))
        )
      )

  private def citationOf(n: JsonObject): Option[Gazetteer.GazName.Citation] =
    val cites = n("citations").flatMap(_.asArray).getOrElse(Vector.empty).flatMap { c =>
      c.asString.orElse(
        c.asObject.flatMap(o =>
          str(o, "label", "@id", "id").map { l =>
            val year = o("year").flatMap(y => y.asString.orElse(y.asNumber.map(_.value))).map(_.trim).filter(_.nonEmpty)
            year.fold(l)(y => s"$l ($y)")
          }
        )
      )
    }
    Option.when(cites.nonEmpty)(Gazetteer.GazName.Citation.lifted(cites.distinct.mkString("; ")))

  private def readNames(f: JsonObject): Vector[Gazetteer.GazName] =
    f("names").flatMap(_.asArray).getOrElse(Vector.empty).flatMap { j =>
      j.asString
        .map(s => Gazetteer.GazName(Gazetteer.GazName.Name.lifted(s)))
        .orElse(j.asObject.flatMap { o =>
          str(o, "toponym", "name", "label").map(t =>
            Gazetteer.GazName(
              Gazetteer.GazName.Name.lifted(t),
              Gazetteer.GazName.Lang.lifted(str(o, "lang", "language").getOrElse("")),
              o("when").flatMap(parseWhen).getOrElse(Place.Period(start = None, end = None)),
              citationOf(o)
            )
          )
        })
    }

  private def readLinks(f: JsonObject): Vector[Gazetteer.GazLink] =
    f("links")
      .flatMap(_.asArray)
      .getOrElse(Vector.empty)
      .flatMap(_.asObject)
      .flatMap { o =>
        for
          rel <- str(o, "type", "relation").flatMap(s => Gazetteer.LinkMatch.ofLpf(Gazetteer.LinkMatch.Wire.lifted(s)))
          id <- str(o, "identifier", "id", "@id")
            .flatMap(s => Gazetteer.ExternalId.parse(Gazetteer.ExternalId.Reference.lifted(s)))
        yield Gazetteer.GazLink(id, rel)
      }
      .distinctBy(_.id)

  private def readDescriptions(f: JsonObject): Vector[Gazetteer.GazDescription] =
    f("descriptions")
      .flatMap(_.asArray)
      .getOrElse(Vector.empty)
      .flatMap { j =>
        j.asString
          .map(s => Gazetteer.GazDescription(Gazetteer.GazDescription.Text.lifted(s)))
          .orElse(
            j.asObject.flatMap(o =>
              str(o, "value", "description", "text").map(v =>
                Gazetteer.GazDescription(
                  Gazetteer.GazDescription.Text.lifted(v),
                  Gazetteer.GazDescription.Lang.lifted(str(o, "lang", "language").getOrElse(""))
                )
              )
            )
          )
      }
      .map(d =>
        Gazetteer.GazDescription(
          Gazetteer.GazDescription.Text.lifted(Gazetteer.GazDescription.Text.rawOf(d.text).trim),
          Gazetteer.GazDescription.Lang
            .lifted(Gazetteer.GazDescription.Lang.rawOf(d.lang).trim.toLowerCase(Locale.ROOT))
        )
      )
      .filter(d => Gazetteer.GazDescription.Text.rawOf(d.text).nonEmpty)
      .distinctBy(d => (Gazetteer.GazDescription.Lang.rawOf(d.lang), Gazetteer.GazDescription.Text.rawOf(d.text)))

  private def readRelations(
      f: JsonObject,
      props: JsonObject,
      resolveParent: String => Place.Id
  ): Vector[Gazetteer.GazRecord.Relation] =
    val arrays = List(f("relations"), props("relations"), props("part_of"), props("partOf"), props("parents")).flatten
      .flatMap(_.asArray)
      .flatten
    val declared = arrays.flatMap { j =>
      j.asString
        .map(p => Gazetteer.GazRecord.Relation(resolveParent(p.trim)))
        .orElse(j.asObject.flatMap { o =>
          str(o, "relationTo", "relation_to", "parent", "parentId", "parent_id", "target")
            .map(p => Gazetteer.GazRecord.Relation(resolveParent(p)))
        })
    }
    val flat = str(props, "parent", "part_of", "partOf", "parentId")
      .map(p => Gazetteer.GazRecord.Relation(resolveParent(p)))
      .toVector
    (declared ++ flat).toVector
      .filter(rel => Place.Id.rawOf(rel.parent).nonEmpty)
      .distinctBy(_.parent)
      .sortBy(rel => Place.Id.rawOf(rel.parent))

  private def parseKind(s: String): Option[Place.Kind] =
    val k = s.trim.toLowerCase(Locale.ROOT)
    Option.when(Place.Kind.known.contains(k))(Place.Kind.lifted(k))

  private def placeIdOf(
      own: Option[Gazetteer.ExternalId],
      ref: String,
      dataset: Gazetteer.DatasetName,
      bareIds: Boolean
  ): Place.Id =
    if bareIds then Place.Id.lifted(ref)
    else Gazetteer.placeIdFor(own, Gazetteer.GazRecord.Ref.lifted(ref), dataset)

  private[gazetteer] def fromFeature(
      j: Json,
      dataset: Gazetteer.DatasetName,
      ordinal: Int,
      defaultKind: Place.Kind,
      defaultSource: Option[Gazetteer.SourceInfo.Key],
      bareIds: Boolean
  ): Either[Problem, Gazetteer.GazRecord] =
    j.asObject
      .toRight(
        Problem.Unreadable(
          where = Problem.Where.lifted(s"feature #$ordinal"),
          damage = Problem.Damage.lifted("not a JSON object")
        )
      )
      .flatMap { f =>
        val props = f("properties").flatMap(_.asObject).getOrElse(JsonObject.empty)
        val label = str(props, "title", "name", "NAME", "label", "ADMIN", "NAME_LONG", "toponym")
          .orElse(str(f, "title", "label"))
          .orElse(
            f("names")
              .flatMap(_.asArray)
              .flatMap(_.headOption)
              .flatMap(n => n.asString.orElse(n.asObject.flatMap(str(_, "toponym", "name"))))
          )
          .getOrElse("")
        val id = str(f, "@id", "id")
          .orElse(str(props, "@id", "id", "pid"))
          .getOrElse(if label.nonEmpty then Gazetteer.slug(label) else s"feature_$ordinal")
        if id.isEmpty then
          Left(Problem.Missing(field = Problem.Field.lifted("id"), where = Problem.Where.lifted(s"feature #$ordinal")))
        else
          val kind = str(props, "kind")
            .flatMap(parseKind)
            .orElse(
              f("types")
                .orElse(props("types"))
                .flatMap(_.asArray)
                .getOrElse(Vector.empty)
                .flatMap(t => t.asString.orElse(t.asObject.flatMap(str(_, "label", "identifier", "sourceLabel"))))
                .flatMap(parseKind)
                .headOption
            )
            .orElse(str(props, "featureType", "feature_type", "TYPE").flatMap(parseKind))
            .getOrElse(defaultKind)
          val span = f("when")
            .flatMap(parseWhen)
            .orElse(props("when").flatMap(parseWhen))
            .orElse(propertyPeriod(props))
            .getOrElse(Place.Period(start = None, end = None))
          val resolveParent: String => Place.Id = parent =>
            Gazetteer.ExternalId
              .parse(Gazetteer.ExternalId.Reference.lifted(parent))
              .map(e => placeIdOf(Some(e), parent, dataset, bareIds = false))
              .getOrElse(placeIdOf(None, parent, dataset, bareIds))
          val ownKeys = Set("title", "kind", "source")
          val leftover = JsonObject.fromIterable(props.fields.filterNot((key, _) => ownKeys.contains(key)))
          val own = Gazetteer.ExternalId.parse(Gazetteer.ExternalId.Reference.lifted(id))
          val names = readNames(f)
          val all =
            if names.exists(n => Gazetteer.GazName.Name.rawOf(n.name) == label) then names
            else names :+ Gazetteer.GazName(Gazetteer.GazName.Name.lifted(label))
          Right(
            Gazetteer.GazRecord(
              ref = Gazetteer.GazRecord.Ref.lifted(own.map(o => Gazetteer.ExternalId.Key.rawOf(o.key)).getOrElse(id)),
              own = own,
              placeId = placeIdOf(own, id, dataset, bareIds),
              label = Gazetteer.GazRecord.Label.lifted(if label.nonEmpty then label else id),
              kind = Gazetteer.GazRecord.Kind.lifted(Place.Kind.rawOf(kind)),
              geometry = f("geometry")
                .filterNot(_.isNull)
                .map(g => Gazetteer.GazGeometry.GeoJson(Gazetteer.GazGeometry.GeoJson.Text.lifted(written(g)))),
              span = span,
              names = Gazetteer.mergeNames(all),
              links = readLinks(f).filterNot(l => own.contains(l.id)),
              relations = readRelations(f, props, resolveParent),
              source = str(props, "source", "citation")
                .orElse(str(f, "source"))
                .map(s => Gazetteer.GazRecord.Source.lifted(s))
                .orElse(defaultSource.map(k => Gazetteer.GazRecord.Source.lifted(Gazetteer.SourceInfo.Key.rawOf(k)))),
              properties = Option.when(leftover.nonEmpty)(
                Gazetteer.GazRecord.Properties.lifted(written(Json.fromJsonObject(leftover)))
              ),
              descriptions = readDescriptions(f),
              itemClass = str(props, "class").map(c => Gazetteer.GazRecord.ItemClass.lifted(c))
            )
          )
      }

  private[gazetteer] def dataset(top: JsonObject, sidecar: Option[JsonObject]): Gazetteer.LpfDataset =
    def pick(keys: String*): Option[String] = sidecar.flatMap(str(_, keys*)).orElse(str(top, keys*))
    val when = sidecar
      .flatMap(_("when"))
      .orElse(top("when"))
      .flatMap(parseWhen)
      .getOrElse(Place.Period(start = None, end = None))
    Gazetteer.LpfDataset(
      title = pick("title", "name", "label").map(Gazetteer.LpfDataset.Title.lifted),
      citation = pick("citation", "bibliographicCitation", "attribution").map(Gazetteer.LpfDataset.Citation.lifted),
      licence = pick("license", "licence", "rights").map(Gazetteer.LpfDataset.Licence.lifted),
      span = when
    )

  private[gazetteer] def fromTsvRow(
      header: Vector[String],
      cells: Vector[String],
      dataset: Gazetteer.DatasetName,
      line: Int,
      defaultSource: Option[Gazetteer.SourceInfo.Key],
      bareIds: Boolean
  ): Either[Problem, Gazetteer.GazRecord] =
    val row =
      header
        .map(_.trim.toLowerCase(Locale.ROOT))
        .zip(cells.map(_.trim) ++ Vector.fill(header.size)(""))
        .toMap
    def get(k: String): Option[String] = row.get(k).filter(_.nonEmpty)
    (get("id"), get("title")) match
      case (None, _) =>
        Left(Problem.Missing(field = Problem.Field.lifted("id"), where = Problem.Where.lifted(s"line $line")))
      case (_, None) =>
        Left(Problem.Missing(field = Problem.Field.lifted("title"), where = Problem.Where.lifted(s"line $line")))
      case (Some(ref), Some(title)) =>
        val own = Gazetteer.ExternalId.parse(Gazetteer.ExternalId.Reference.lifted(ref))
        val variants = get("variants").toVector.flatMap(_.split(";").toVector).map(_.trim).filter(_.nonEmpty).map { v =>
          val at = v.lastIndexOf('@')
          if at > 0 && v.drop(at + 1).matches("[A-Za-z]{2,3}(-[A-Za-z0-9]+)?") then
            Gazetteer.GazName(
              Gazetteer.GazName.Name.lifted(v.take(at).trim),
              Gazetteer.GazName.Lang.lifted(v.drop(at + 1))
            )
          else Gazetteer.GazName(Gazetteer.GazName.Name.lifted(v))
        }
        val links = get("matches").toVector
          .flatMap(_.split(";").toVector)
          .flatMap(ref => Gazetteer.ExternalId.parse(Gazetteer.ExternalId.Reference.lifted(ref)))
          .filterNot(own.contains)
          .distinct
          .map(Gazetteer.GazLink(_, Gazetteer.LinkMatch.CloseMatch))
        val point = for
          lon <- get("lon").flatMap(_.toDoubleOption)
          lat <- get("lat").flatMap(_.toDoubleOption)
        yield Gazetteer.GazGeometry.GeoJson(
          Gazetteer.GazGeometry.GeoJson.Text.lifted(s"""{"type":"Point","coordinates":[$lon,$lat]}""")
        )
        val kind = get("types")
          .flatMap(t => t.split(";").toVector.flatMap(parseKind).headOption)
          .getOrElse(Place.Kind.lifted("site"))
        val sp = Place.Period(start = get("start").flatMap(parseYear), end = get("end").flatMap(parseYear))
        val props = Vector.newBuilder[(String, Json)]
        get("ccodes").foreach(c =>
          props += "ccodes" -> Json.fromValues(
            c.split("[;,]").toVector.map(_.trim).filter(_.nonEmpty).map(Json.fromString)
          )
        )
        get("types").foreach(t => props += "types" -> Json.fromString(t))
        val propsFields = props.result()
        Right(
          Gazetteer.GazRecord(
            ref = Gazetteer.GazRecord.Ref.lifted(own.map(o => Gazetteer.ExternalId.Key.rawOf(o.key)).getOrElse(ref)),
            own = own,
            placeId = placeIdOf(own, ref, dataset, bareIds),
            label = Gazetteer.GazRecord.Label.lifted(title),
            kind = Gazetteer.GazRecord.Kind.lifted(Place.Kind.rawOf(kind)),
            geometry = point.orElse(
              get("geowkt").map(w => Gazetteer.GazGeometry.Wkt(Gazetteer.GazGeometry.Wkt.Text.lifted(w)))
            ),
            span = sp,
            names = Gazetteer.mergeNames(Gazetteer.GazName(Gazetteer.GazName.Name.lifted(title)) +: variants),
            links = links,
            relations = Vector.empty,
            source = get("title_source")
              .map(s => Gazetteer.GazRecord.Source.lifted(s))
              .orElse(defaultSource.map(k => Gazetteer.GazRecord.Source.lifted(Gazetteer.SourceInfo.Key.rawOf(k)))),
            properties = Option.when(propsFields.nonEmpty)(
              Gazetteer.GazRecord.Properties.lifted(written(Json.obj(propsFields*)))
            ),
            descriptions = get("description")
              .map(d => Gazetteer.GazDescription(Gazetteer.GazDescription.Text.lifted(d)))
              .toVector,
            itemClass = None
          )
        )

  private[gazetteer] def tsvCells(line: String): Vector[String] = line.split("\t", -1).toVector

  private def looksLikeNdjson(text: String): Boolean =
    val lines = text.linesIterator.filter(_.trim.nonEmpty).toVector
    lines.size > 1 && lines.forall(_.trim.startsWith("{"))

  private[gazetteer] def ndjson(
      text: String,
      dataset: Gazetteer.DatasetName,
      defaultKind: Place.Kind,
      defaultSource: Option[Gazetteer.SourceInfo.Key],
      bareIds: Boolean
  ): Either[Problems, Vector[Gazetteer.GazRecord]] =
    val lines: Vector[(String, Int)] = text.linesIterator.zipWithIndex.toVector
    val start: Either[Problems, Vector[Gazetteer.GazRecord]] = Right(Vector.empty)
    lines.foldLeft(start) { (acc: Either[Problems, Vector[Gazetteer.GazRecord]], pair: (String, Int)) =>
      val line: String = pair._1
      val n: Int = pair._2
      val trimmed: String = line.trim
      if trimmed.isEmpty then acc
      else
        acc.flatMap((records: Vector[Gazetteer.GazRecord]) =>
          parse(trimmed).left
            .map(problem =>
              one(problem match
                case Problem.Unreadable(_, damage) =>
                  Problem.Unreadable(where = Problem.Where.lifted(s"line ${n + 1}"), damage = damage)
                case other => other)
            )
            .flatMap(
              fromFeature(_, dataset, n, defaultKind, defaultSource, bareIds).left.map(one).map(records :+ _)
            )
        )
    }

  private[gazetteer] def document(
      text: String,
      defaultKind: Place.Kind,
      dataset: Gazetteer.DatasetName,
      defaultSource: Option[Gazetteer.SourceInfo.Key],
      bareIds: Boolean
  ): Either[Problems, Vector[Gazetteer.GazRecord]] =
    if looksLikeNdjson(text) then ndjson(text, dataset, defaultKind, defaultSource, bareIds)
    else
      def featuresOf(doc: Json): Either[Problem, Vector[Json]] =
        doc.asArray
          .orElse(doc.asObject.flatMap(_("features")).flatMap(_.asArray))
          .orElse(
            doc.asObject
              .filter(o => o("geometry").isDefined || o("properties").isDefined)
              .map(o => Vector(Json.fromJsonObject(o)))
          )
          .toRight(Problem.NotFeatures(where = Problem.Where.lifted("the document")))
      parse(text).left.map(one).flatMap((doc: Json) => featuresOf(doc).left.map(one)).flatMap { (fs: Vector[Json]) =>
        val pairs: Vector[(Json, Int)] = fs.zipWithIndex
        val start: Either[Problems, Vector[Gazetteer.GazRecord]] = Right(Vector.empty)
        pairs.foldLeft(start) { (acc: Either[Problems, Vector[Gazetteer.GazRecord]], pair: (Json, Int)) =>
          val f: Json = pair._1
          val i: Int = pair._2
          acc.flatMap((records: Vector[Gazetteer.GazRecord]) =>
            fromFeature(f, dataset, i, defaultKind, defaultSource, bareIds).left.map(one).map(records :+ _)
          )
        }
      }
