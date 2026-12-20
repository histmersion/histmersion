package com.histmersion
package operations.registry

import api.kernel.Markdown
import api.kernel.operation.{Answer, Asked, Catalogue, Command, Operation, Permission, Rendered, Requires}
import kernel.boundary.text.Show.shown

import io.circe.Json
import io.circe.syntax.*
import sttp.apispec.circe.*
import sttp.model.{Header, HeaderNames, MediaType, QueryParams, StatusCode}
import sttp.tapir.{EndpointInput, EndpointIO, Schema, SchemaType}
import sttp.tapir.docs.apispec.schema.TapirSchemaToJsonSchema
import sttp.tapir.model.ServerRequest

final class Tool private (
    val name: Operation.Id,
    val summary: Operation.Summary,
    val guidance: Option[Operation.Guidance],
    val command: Command,
    val input: Json,
    aliases: Vector[Tool.Alias],
    answered: (StatusCode, String, Asked) => Tool.Result
):
  def permission: Permission.Name = command.permission

  def description: String = guidance.fold(summary.shown)(_.shown)

  def inputSchema: String = input.noSpaces

  def answer(request: Tool.Request, reply: InProcess.Reply): Tool.Result =
    reply.body.fold(Tool.Result.Refused(s"the server answered ${reply.status.code.toString} with nothing"))(body =>
      answered(reply.status, body, request.asked)
    )

  def request(original: ServerRequest, arguments: Json): Either[Tool.Result, Tool.Request] =
    val captures = command.path.filter(_.role == Command.Segment.Role.Capture).map(_.text.shown)
    captures.find(capture => Tool.argument(arguments, capture).isEmpty) match
      case Some(missing) => Left(Tool.Result.Refused(s"the argument $missing is missing"))
      case None          =>
        val segments = command.path.flatMap { segment =>
          segment.role match
            case Command.Segment.Role.Fixed   => Some(segment.text.shown)
            case Command.Segment.Role.Capture => Tool.argument(arguments, segment.text.shown)
        }
        val query = QueryParams.fromMultiSeq(
          command.parameters.flatMap(parameter =>
            Tool
              .arguments(
                arguments,
                aliases.find(_.parameter == parameter.name.shown).fold(parameter.name.shown)(_.argument)
              )
              .map(values => parameter.name.shown -> values)
          )
        )
        val body = command.body match
          case Command.Body.Json => arguments.hcursor.downField(Tool.bodyField).focus.map(_.noSpaces)
          case Command.Body.Text => arguments.hcursor.downField(Tool.bodyField).as[String].toOption
          case Command.Body.Empty | Command.Body.Binary => None
        val headers = original.headers.filterNot(header =>
          header.is(HeaderNames.ContentType) || header.is(HeaderNames.ContentLength)
        ) ++ body.map(_ =>
          Header.contentType(if command.body == Command.Body.Text then MediaType.TextPlain
          else MediaType.ApplicationJson)
        )
        val forwarded = original.withOverride(
          methodOverride = Some(Command.sent(command.method)),
          uriOverride = Some(original.uri.withPath(segments).withParams(query)),
          protocolOverride = None,
          connectionInfoOverride = None,
          pathSegmentsOverride = Some(segments.toList),
          queryParametersOverride = Some(query),
          headersOverride = Some(headers)
        )
        val asked = Asked(
          captures = command.path
            .filter(_.role == Command.Segment.Role.Capture)
            .flatMap(segment => Tool.argument(arguments, segment.text.shown)),
          parameters = query.toSeq.toVector,
          body = body
        )
        Right(Tool.Request(Calling.mcp(forwarded), body, asked))

object Tool:
  enum Result derives CanEqual:
    case Answered(text: String)
    case Refused(text: String)

  final case class Request(request: ServerRequest, body: Option[String], asked: Asked)

  trait Rendering[Op[_, _]]:
    def markdown[I, O](declared: Op[I, O], asked: I, answer: O): Option[Markdown]

  object Rendering:
    def of[Op[_, _]](rendered: Rendered[Op]): Rendering[Op] = new Rendering[Op]:
      def markdown[I, O](declared: Op[I, O], asked: I, answer: O): Option[Markdown] =
        Some(rendered.markdown(declared, asked, answer))

    def json[Op[_, _]]: Rendering[Op] = new Rendering[Op]:
      def markdown[I, O](declared: Op[I, O], asked: I, answer: O): Option[Markdown] = None

  private def bodyField: String = "body"

  def of[Op[_, _], I, O](catalogue: Catalogue[Op], declared: Op[I, O] & Requires[?], rendering: Rendering[Op]): Tool =
    val operation = catalogue.operation(declared)
    val command = catalogue.command(declared)
    val aliases = command.parameters.map(parameter =>
      Alias(parameter = parameter.name.shown, argument = catalogue.toolArgument(parameter.name).shown)
    )
    Tool(
      name = operation.id,
      summary = operation.summary,
      guidance = catalogue.guidance(declared),
      command = command,
      input = schema(operation, aliases),
      aliases = aliases,
      answered = (status, body, asked) =>
        Answer.of(operation, status.code, body) match
          case Answer.Answered(value) =>
            val rendered = asked.input(operation).flatMap(input => rendering.markdown(declared, input, value))
            Result.Answered(rendered.fold(body)(_.shown))
          case Answer.Refused(error) => Result.Refused(error.problems.toVector.map(_.text.shown).mkString("\n"))
          case Answer.Garbled        => Result.Refused(s"the server answered ${status.code.toString}: $body")
    )

  private def argument(arguments: Json, name: String): Option[String] =
    arguments.hcursor.downField(name).focus.filterNot(_.isNull).map(value => value.asString.getOrElse(value.noSpaces))

  private def arguments(arguments: Json, name: String): Option[Seq[String]] =
    arguments.hcursor
      .downField(name)
      .focus
      .filterNot(_.isNull)
      .map(value =>
        value.asArray.fold(Seq(value.asString.getOrElse(value.noSpaces)))(
          _.map(item => item.asString.getOrElse(item.noSpaces))
        )
      )

  private def schema[I, O](operation: Operation[I, O], aliases: Vector[Alias]): Json =
    val fields = basics(operation.endpoint.input).collect {
      case EndpointInput.PathCapture(name, codec, info) =>
        Field(name.getOrElse("value"), info.description.fold(codec.schema)(codec.schema.description))
      case EndpointInput.Query(name, _, codec, info) =>
        Field(
          aliases.find(_.parameter == name).fold(name)(_.argument),
          info.description.fold(codec.schema)(codec.schema.description)
        )
      case EndpointIO.Body(_, codec, _) => Field(bodyField, codec.schema)
    }
    val described = fields.map(field =>
      field.name -> TapirSchemaToJsonSchema(present(field.schema), markOptionsAsNullable = false).asJson
    )
    val definitions = described.flatMap((_, json) =>
      json.hcursor.downField("$defs").focus.flatMap(_.asObject).toVector.flatMap(_.toVector)
    )
    val properties = described.map((name, json) => name -> json.mapObject(_.remove("$defs").remove("$schema")))
    val dialect = TapirSchemaToJsonSchema(Schema.schemaForUnit, markOptionsAsNullable = false).asJson.hcursor
      .downField("$schema")
      .focus
    Json.fromFields(
      dialect.map("$schema" -> _).toVector ++ Vector(
        "title" -> Json.fromString(s"${operation.id.shown}Input"),
        "type" -> Json.fromString("object"),
        "properties" -> Json.fromFields(properties)
      ) ++
        Option.when(fields.exists(!_.schema.isOptional))(
          "required" -> Json.fromValues(fields.filterNot(_.schema.isOptional).map(field => Json.fromString(field.name)))
        ) ++
        Option.when(definitions.nonEmpty)("$defs" -> Json.fromFields(definitions.distinctBy(_._1)))
    )

  final private case class Field(name: String, schema: Schema[?])

  final private case class Alias(parameter: String, argument: String)

  private def present(schema: Schema[?]): Schema[?] = schema.schemaType match
    case SchemaType.SOption(element) => schema.description.fold(element)(element.description)
    case _                           => schema

  private def basics(input: EndpointInput[?]): Vector[EndpointInput.Basic[?]] = input match
    case EndpointInput.Pair(left, right, _, _) => basics(left) ++ basics(right)
    case EndpointIO.Pair(left, right, _, _)    => basics(left) ++ basics(right)
    case EndpointInput.MappedPair(pair, _)     => basics(pair)
    case EndpointIO.MappedPair(pair, _)        => basics(pair)
    case basic: EndpointInput.Basic[?]         => Vector(basic)
    case _                                     => Vector.empty
