package com.histmersion
package api.kernel.operation

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.model.{MediaType, Method as WireMethod}
import sttp.tapir.{EndpointInput, EndpointIO}

final case class Command(
    words: Vector[Command.Word],
    summary: Operation.Summary,
    permission: Permission.Name,
    method: Command.Method,
    path: Vector[Command.Segment],
    parameters: Vector[Command.Parameter],
    body: Command.Body,
    projection: Option[Projection] = None
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Command:
  final case class Listing(commands: Vector[Command]) derives KindlingsJsonValueCodec, KindlingsSchema:
    def permitted(permissions: Set[Permission.Name]): Listing =
      Listing(commands.filter(command => permissions.contains(command.permission)))

    def clashes: Vector[Vector[Word]] =
      commands
        .groupBy(_.words)
        .collect { case (words, same) if same.sizeIs > 1 => words }
        .toVector
        .sorted(using Ordering.Implicits.seqOrdering[Vector, Word])

  type Word = Word.T
  object Word extends Newtype[String, Pure]:
    def of(id: Operation.Id): Vector[Word] =
      val whole: Word = lift.carried(id)
      unwrap(whole).split('_').toVector.filter(_.nonEmpty).map(part => carry(part))

  enum Method derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("GET") case Get
    @named("POST") case Post
    @named("PUT") case Put
    @named("PATCH") case Patch
    @named("DELETE") case Delete

  def method(wire: WireMethod): Method =
    Method.values.find(candidate => sent(candidate).method.equalsIgnoreCase(wire.method)).getOrElse(Method.Get)

  def sent(method: Method): WireMethod = method match
    case Method.Get    => WireMethod.GET
    case Method.Post   => WireMethod.POST
    case Method.Put    => WireMethod.PUT
    case Method.Patch  => WireMethod.PATCH
    case Method.Delete => WireMethod.DELETE

  final case class Segment(role: Segment.Role, text: Segment.Text) derives KindlingsJsonValueCodec, KindlingsSchema

  object Segment:
    enum Role derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("fixed") case Fixed
      @named("capture") case Capture

    type Text = Text.T
    object Text extends Newtype[String, Pure]:
      private[operation] def of(text: String): Text = carry(text)

  final case class Parameter(name: Parameter.Name, presence: Parameter.Presence, about: Option[Parameter.About])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Parameter:
    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[operation] def of(text: String): Name = carry(text)

    type About = About.T
    object About extends Newtype[String, Pure]:
      private[operation] def of(text: String): About = carry(text)

    enum Presence derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("required") case Required
      @named("optional") case Optional

  enum Body derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("none") case Empty
    @named("json") case Json
    @named("text") case Text
    @named("binary") case Binary

  def of[I, O](
      operation: Operation[I, O],
      words: Vector[Word],
      permission: Permission.Name,
      projection: Option[Projection] = None
  ): Command =
    val inputs = basics(operation.endpoint.input)
    Command(
      words = words,
      summary = operation.summary,
      permission = permission,
      method = operation.endpoint.method.fold(Method.Get)(Command.method),
      path = inputs.collect {
        case EndpointInput.FixedPath(text, _, _)   => Segment(Segment.Role.Fixed, Segment.Text.of(text))
        case EndpointInput.PathCapture(name, _, _) =>
          Segment(Segment.Role.Capture, Segment.Text.of(name.getOrElse("value")))
      },
      parameters = inputs.collect { case EndpointInput.Query(name, _, codec, info) =>
        Parameter(
          name = Parameter.Name.of(name),
          presence = if codec.schema.isOptional then Parameter.Presence.Optional else Parameter.Presence.Required,
          about = info.description.map(Parameter.About.of)
        )
      },
      body = if operation.exchange.input.transfer == Input.Transfer.Streamed then Body.Binary
      else
        inputs
          .collectFirst {
            case body: EndpointIO.Body[?, ?]        => Command.body(body)
            case bodies: EndpointIO.OneOfBody[?, ?] =>
              if bodies.variants.flatMap(_.body.left.toOption).exists(Command.body(_) == Body.Binary) then Body.Binary
              else Body.Empty
          }
          .getOrElse(Body.Empty)
      ,
      projection = projection
    )

  private def basics(input: EndpointInput[?]): Vector[EndpointInput.Basic[?]] = input match
    case EndpointInput.Pair(left, right, _, _) => basics(left) ++ basics(right)
    case EndpointIO.Pair(left, right, _, _)    => basics(left) ++ basics(right)
    case EndpointInput.MappedPair(pair, _)     => basics(pair)
    case EndpointIO.MappedPair(pair, _)        => basics(pair)
    case basic: EndpointInput.Basic[?]         => Vector(basic)
    case _                                     => Vector.empty

  private def body(input: EndpointIO.Body[?, ?]): Body =
    if input.codec.format.mediaType.equals(MediaType.ApplicationJson) then Body.Json
    else if input.codec.format.mediaType.equals(MediaType.ApplicationOctetStream) then Body.Binary
    else Body.Text
