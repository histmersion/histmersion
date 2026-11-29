package com.histmersion
package api.jobs
import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import sttp.tapir.SchemaType.SProduct
import com.histmersion.api.RegisteredJobKinds
import com.histmersion.api.given
import com.histmersion.util.json.JsonCodec
import com.histmersion.api.json.NewtypeCodecs.given
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.RawJson.equality
import sttp.tapir.SchemaType.SProductField
import sttp.tapir.{FieldName, Schema}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class JobDetail private (values: Map[JobDetail.Field.Name, Json]) derives CanEqual:
  def json(name: JobDetail.Field.Name): Option[Json] = values.get(name)

  def set[A](field: JobDetail.Field[A], a: A): JobDetail =
    JobDetail(field.jsonOf(a).fold(values - field.name)(j => values.updated(field.name, j)))

  def change[A](field: JobDetail.Field[A])(f: A => A): JobDetail =
    set(field, f(field.of(this)))

@tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
object JobDetail:
  val empty: JobDetail = JobDetail(Map.empty)

  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
  val Purpose: Field[Option[JobKinds.Subject]] =
    new com.histmersion.api.jobs.JobDetail.Field(Field.Name("about"), None)

  private def fields: List[Field[?]] = RegisteredJobKinds.all.details

  @tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  given JsonValueCodec[JobDetail] = JsonCodec.mapped[JobDetail, Json](
    d => Json.Obj(JsonObject.fromIterable(fields.map(f => f.name.value -> d.values.getOrElse(f.name, f.defaultJson)))),
    json =>
      json.asObject.toRight("JobDetail").flatMap { o =>
        val read =
          fields.map(f => o(f.name.value).filterNot(_.isNull).fold(Right(None))(j => f.canonical(j)).map(f.name -> _))
        read
          .collectFirst { case Left(e) => e }
          .toLeft(JobDetail(read.collect { case Right((n, Some(j))) => n -> j }.toMap))
      }
  )

  given Schema[JobDetail] =
    Schema(SProduct(fields.map(_.schemaField)), Some(Schema.SName("com.histmersion.api.jobs.JobDetail")))

  def subject(j: JobInfo): Option[JobKinds.Subject] = RegisteredJobKinds.all.subject(j)

  final class Field[A](val name: Field.Name, val default: A)(using
      codec: JsonValueCodec[A],
      schema: Schema[A]
  ):
    private[histmersion] lazy val defaultJson: Json = default.asJson

    def of(d: JobDetail): A = d.json(name).flatMap(_.as[A].toOption).getOrElse(default)

    def apply(a: A): JobDetail = empty.set(this, a)

    private[histmersion] def jsonOf(a: A): Option[Json] = Option(a.asJson).filterNot(_ == defaultJson)

    private[histmersion] def canonical(json: Json): Either[String, Option[Json]] = json.as[A].map(jsonOf)

    @tolerated(LintRule.Copy, "pending G19 (lenses instead of .copy)")
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private[histmersion] def schemaField: SProductField[JobDetail] =
      SProductField[JobDetail, A](FieldName((name).value), schema.copy(isOptional = true), d => Some(of(d)))

  object Field:
    type Name = Name.T
    object Name extends Newtype[String, Pure]
