package com.histmersion
package cli.kernel

import api.kernel.operation.Projection
import kernel.boundary.cli.NewtypeCli.spelled

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

import scala.util.control.NonFatal

object Fields:
  def decoded(text: String): Either[String, Json] =
    try Right(readFromString[Json](text))
    catch case NonFatal(_) => Left("not valid JSON")

  def objectOf(fields: Vector[(String, Json)]): Json = Json.fromJsonObject(JsonObject(fields))

  def body(text: String): String =
    val normalized = text.stripPrefix("\ufeff")
    val lines = normalized.split("\n", -1).toVector
    val end = lines.drop(1).indexWhere(_.trim == "---") + 1
    if lines.headOption.exists(_.trim == "---") && end > 0 then
      normalized.drop(lines.take(end + 1).mkString("\n").length + 1)
    else text

  def projected(invocation: Invocation, files: FileAccess): Either[String, Invocation] =
    invocation.command.projection match
      case None             => Right(invocation)
      case Some(projection) =>
        for
          base <- decoded(
            invocation.query
              .collectFirst { case (name, text) if projection.baseline.exists(_.spelled == name) => text }
              .orElse(invocation.body)
              .getOrElse("{}")
          )
          _ <- base.asObject.toRight("the body must be a JSON object")
          _ <- Either.cond(
            projection.alternatives.forall(names =>
              invocation.query.count(pair => names.exists(_.spelled == pair._1)) == 1
            ) || invocation.body.isDefined,
            (),
            "give exactly one of " + projection.alternatives.flatten.map(name => s"--${name.spelled}").mkString(", ")
          )
          positional = projection.argument.zip(invocation.captures.headOption).foldLeft(base) {
            case (value, (name, text)) =>
              set(value = value, path = Vector(name.spelled), replacement = Json.fromString(text))
          }
          switched = projection.switches
            .filterNot(name => invocation.command.parameters.exists(_.name == name))
            .filterNot(name => projection.fields.exists(_.option == name))
            .filterNot(name => projection.action.exists(action => action.apply == name || action.follow == name))
            .foldLeft(positional) { (value, name) =>
              invocation.query
                .collectFirst { case (option, text) if option == name.spelled => text }
                .fold(value)(text =>
                  set(value = value, path = Vector(name.spelled), replacement = Json.fromBoolean(text == "true"))
                )
            }
          changed <- applied(projection, invocation.query, switched, files)
        yield
          val local = projection.fields.map(_.option.spelled).toSet ++
            projection.assignments.map(_.option.spelled) ++
            projection.switches
              .map(_.spelled)
              .filterNot(name => invocation.command.parameters.exists(_.name.spelled == name)) ++ projection.baseline
              .map(_.spelled) ++ Option.when(projection.confirmation.nonEmpty)("yes") ++ projection.job.map(
              _.noWait.spelled
            )
          Invocation(
            invocation.command,
            invocation.captures,
            invocation.query.filterNot(pair => local.contains(pair._1)),
            Some(writeToString(changed)),
            invocation.output
          )

  private def applied(
      projection: Projection,
      options: Vector[(String, String)],
      base: Json,
      files: FileAccess
  ): Either[String, Json] =
    var result: Either[String, Json] = Right(base)
    projection.groups.foreach { group =>
      val members = (projection.fields.filter(_.path.headOption.contains(group.path)).map(_.option.spelled) ++
        projection.assignments.filter(_.path.headOption.contains(group.path)).map(_.option.spelled)).toSet
      val supplied = options.exists(pair => members.contains(pair._1))
      val cleared = group.clear.exists(name => options.exists(pair => pair._1 == name.spelled && pair._2 == "true"))
      if supplied && cleared then
        result =
          Left(s"--${group.clear.fold("")(_.spelled)} with --${group.path.spelled}-* flags: give one or the other")
      else if supplied || cleared then
        result = result.map(value =>
          set(value = value, path = Vector(group.path.spelled), replacement = objectOf(Vector.empty))
        )
    }
    projection.fields.foreach { field =>
      val values = options.collect { case (name, value) if name == field.option.spelled => value }
      if values.nonEmpty then
        result = result.flatMap { current =>
          encoded(field.encoding, values, files)
            .map { value =>
              val path = field.path.map(_.spelled)
              val combined = field.encoding match
                case Projection.Encoding.Reason | Projection.Encoding.Pair =>
                  Json.fromValues(
                    at(current, path).flatMap(_.asArray).getOrElse(Vector.empty) ++ value.asArray.getOrElse(
                      Vector.empty
                    )
                  )
                case Projection.Encoding.Range =>
                  objectOf(
                    at(current, path).flatMap(_.asObject).map(_.fields).getOrElse(Vector.empty) ++
                      value.asObject.map(_.fields).getOrElse(Vector.empty)
                  )
                case Projection.Encoding.Text | Projection.Encoding.Trimmed | Projection.Encoding.Csv |
                    Projection.Encoding.Json | Projection.Encoding.TextFile | Projection.Encoding.BodyFile |
                    Projection.Encoding.JsonFile | Projection.Encoding.JsonArrayFile | Projection.Encoding.Span |
                    Projection.Encoding.Repeated =>
                  value
              set(value = current, path = path, replacement = combined)
            }
            .left
            .map(problem => s"--${field.option.spelled}: $problem")
        }
    }
    projection.assignments.foreach { assignment =>
      val values = options.collect { case (name, value) if name == assignment.option.spelled => value }
      if values.nonEmpty then
        result = result.flatMap { current =>
          values
            .foldLeft[Either[String, Vector[Json]]](Right(Vector.empty)) { (before, text) =>
              for held <- before; value <- assigned(text, assignment) yield held :+ value
            }
            .map(values =>
              set(value = current, path = assignment.path.map(_.spelled), replacement = Json.fromValues(values))
            )
            .left
            .map(problem => s"--${assignment.option.spelled}: $problem")
        }
    }
    result

  private def assigned(text: String, assignment: Projection.Assignment): Either[String, Json] =
    val index = text.indexOf('=')
    val key = text.take(index.max(0)).trim
    val value = if index < 0 then "" else text.drop(index + 1).trim
    if key.isEmpty || value.isEmpty then Left(s"not <${assignment.key.spelled}>=<${assignment.value.spelled}>")
    else
      Right(
        objectOf(
          Vector(
            assignment.key.spelled -> Json.fromString(key),
            assignment.value.spelled -> Json.fromString(value)
          )
        )
      )

  private def encoded(encoding: Projection.Encoding, values: Vector[String], files: FileAccess): Either[String, Json] =
    values.lastOption.toRight("missing value").flatMap { text =>
      encoding match
        case Projection.Encoding.Text     => Right(Json.fromString(text))
        case Projection.Encoding.Trimmed  => Right(if text.trim.isEmpty then Json.Null else Json.fromString(text.trim))
        case Projection.Encoding.Csv      => Right(Json.fromValues(csv(text).map(Json.fromString)))
        case Projection.Encoding.Json     => decoded(text)
        case Projection.Encoding.TextFile => files.read(text).map(note => Json.fromString(note.text))
        case Projection.Encoding.BodyFile => files.read(text).map(note => Json.fromString(body(note.text)))
        case Projection.Encoding.JsonFile => files.read(text).flatMap(note => decoded(note.text))
        case Projection.Encoding.JsonArrayFile =>
          files
            .read(text)
            .flatMap(note => decoded(note.text))
            .flatMap(value => value.asArray.toRight("not a JSON list").map(_ => value))
        case Projection.Encoding.Span | Projection.Encoding.Range =>
          text.split(",", -1).toVector.map(_.trim) match
            case Vector(start, end) =>
              for
                a <- start.toLongOption.toRight("not start,end")
                b <- end.toLongOption.toRight("not start,end")
              yield
                val names = if encoding == Projection.Encoding.Span then ("start", "end") else ("from", "to")
                objectOf(Vector(names._1 -> Json.fromLong(a), names._2 -> Json.fromLong(b)))
            case _ => Left("not start,end")
        case Projection.Encoding.Repeated =>
          Right(Json.fromValues(values.map(_.trim).filter(_.nonEmpty).map(Json.fromString)))
        case Projection.Encoding.Reason | Projection.Encoding.Pair =>
          var result: Either[String, Vector[Json]] = Right(Vector.empty)
          values.foreach { value =>
            result = result.flatMap(done => reason(value, encoding).map(done :+ _))
          }
          result.map(Json.fromValues)
    }

  private def csv(text: String): Vector[String] = text.split(',').toVector.map(_.trim).filter(_.nonEmpty)

  private def reason(text: String, encoding: Projection.Encoding): Either[String, Json] =
    val index = text.indexOf('=')
    if index < 1 then Left("not <key>=<reason>")
    else
      val key = text.take(index).trim
      val why = Json.fromString(text.drop(index + 1).trim)
      encoding match
        case Projection.Encoding.Pair =>
          key
            .replace("->", ">")
            .replace('→', '>')
            .split('>')
            .toVector
            .map(_.trim.stripPrefix("[[").stripSuffix("]]").trim) match
            case Vector(src, dst) if src.nonEmpty && dst.nonEmpty =>
              Right(objectOf(Vector("src" -> Json.fromString(src), "dst" -> Json.fromString(dst), "reason" -> why)))
            case _ => Left("not <src>><dst>=<reason>")
        case Projection.Encoding.Reason => Right(objectOf(Vector("citekey" -> Json.fromString(key), "reason" -> why)))
        case Projection.Encoding.Text | Projection.Encoding.Trimmed | Projection.Encoding.Csv |
            Projection.Encoding.Json | Projection.Encoding.TextFile | Projection.Encoding.BodyFile |
            Projection.Encoding.JsonFile | Projection.Encoding.JsonArrayFile | Projection.Encoding.Span |
            Projection.Encoding.Range | Projection.Encoding.Repeated =>
          Left("not a reason field")

  def at(value: Json, path: Vector[String]): Option[Json] =
    path.headOption match
      case None       => Some(value)
      case Some(name) => value.asObject.flatMap(_(name)).flatMap(at(_, path.drop(1)))

  private def set(value: Json, path: Vector[String], replacement: Json): Json =
    path.headOption match
      case None       => replacement
      case Some(name) =>
        val fields = value.asObject.map(_.fields).getOrElse(Vector.empty)
        val child = fields.find(_._1 == name).map(_._2).getOrElse(objectOf(Vector.empty))
        objectOf(
          fields.filterNot(_._1 == name) :+ (name -> set(value = child, path = path.drop(1), replacement = replacement))
        )
