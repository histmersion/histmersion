package com.histmersion
package operations.registry

import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import kernel.boundary.json.Undeclared
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import sttp.capabilities.StreamMaxLengthExceededException
import sttp.tapir.{DecodeResult, EndpointInput, EndpointIO, ValidationError, Validator}
import sttp.tapir.DecodeResult.Error.JsonDecodeException
import sttp.tapir.server.interceptor.DecodeFailureContext
import sttp.tapir.server.interceptor.decodefailure.DefaultDecodeFailureHandler

final case class Undecodable(input: Undecodable.Input, failure: Undecodable.Failure) extends Problem derives CanEqual:
  def outcome: Outcome = Outcome.Usage

object Undecodable:
  type Input = Input.T
  object Input extends Newtype[String, Pure]:
    private[registry] def parameter(name: String): Input = carry(name)

    def of(input: EndpointInput[?]): Input = input match
      case EndpointInput.Query(name, _, _, _)    => carry(name)
      case EndpointInput.PathCapture(name, _, _) => carry(name.getOrElse("path"))
      case EndpointInput.Cookie(name, _, _)      => carry(name)
      case EndpointIO.Header(name, _, _)         => carry(name)
      case EndpointIO.FixedHeader(header, _, _)  => carry(header.name)
      case auth: EndpointInput.Auth[?, ?]        => of(auth.input)
      case _: EndpointIO.Body[?, ?]              => Input("body")
      case _: EndpointIO.StreamBodyWrapper[?, ?] => Input("body")
      case _                                     => Input("request")

  type Sent = Sent.T
  object Sent extends Newtype[String, Pure]:
    private[Undecodable] def of(value: Any): Sent = carry(String.valueOf(value))
    private[registry] def said(text: String): Sent = carry(text)

    private[Undecodable] def from(context: DecodeFailureContext): Option[Sent] = context.failingInput match
      case EndpointInput.Query(name, _, _, _) =>
        context.request.queryParameters.getMulti(name).flatMap(_.headOption).map(text => carry(text))
      case EndpointIO.Header(name, _, _) => context.request.header(name).map(text => carry(text))
      case _                             => None

  type Rule = Rule.T
  object Rule extends Newtype[String, Pure]:
    private[Undecodable] def of(error: ValidationError[?]): Rule =
      carry(DefaultDecodeFailureHandler.ValidationMessages.validationErrorMessage(error))

  type Reported = Reported.T
  object Reported extends Newtype[String, Pure]:
    private[Undecodable] def of(failure: JsonDecodeException): Reported =
      carry(failure.errors.map(_.msg).mkString(", "))

  enum Failure derives CanEqual:
    case Missing
    case Repeated(sent: Sent)
    case Unknown(sent: Sent, known: Vector[Sent])
    case Unreadable(sent: Sent)
    case Unparsable(reported: Reported)
    case Below(sent: Sent, least: Sent)
    case Above(sent: Sent, greatest: Sent)
    case Malformed(sent: Sent, rule: Rule)
    case Stray(keys: Undeclared)
    case Unasked(known: Vector[Sent])

  object Failure:
    def of(failure: DecodeResult.Failure, request: Option[Sent]): NonEmptyVector[Failure] = failure match
      case DecodeResult.Missing                    => NonEmptyVector.one(Missing)
      case DecodeResult.Multiple(values)           => NonEmptyVector.one(Repeated(Sent.of(values.mkString(", "))))
      case DecodeResult.Mismatch(expected, actual) =>
        NonEmptyVector.one(Unknown(sent = Sent.of(actual), known = Vector(Sent.of(expected))))
      case DecodeResult.Error(_, json: JsonDecodeException) => NonEmptyVector.one(Unparsable(Reported.of(json)))
      case DecodeResult.Error(_, StreamMaxLengthExceededException(maxBytes)) =>
        NonEmptyVector.one(Above(sent = Sent("more"), greatest = Sent.of(maxBytes)))
      case DecodeResult.Error(original, _)          => NonEmptyVector.one(Unreadable(Sent.of(original)))
      case DecodeResult.InvalidValue(first :: more) =>
        NonEmptyVector.of(invalid(first, request), more.map(invalid(_, request))*)
      case DecodeResult.InvalidValue(Nil) => NonEmptyVector.one(request.fold(Missing)(Unreadable(_)))

    private def invalid(error: ValidationError[?], request: Option[Sent]): Failure =
      val sent = request.getOrElse(Sent.of(error.invalidValue))
      error.validator match
        case enumeration: Validator.Enumeration[?] => Unknown(sent = sent, known = known(enumeration))
        case Validator.Min(least, _)               => Below(sent = sent, least = Sent.of(least))
        case Validator.Max(greatest, _)            => Above(sent = sent, greatest = Sent.of(greatest))
        case _                                     => Malformed(sent = sent, rule = Rule.of(error))

    private def known[T](enumeration: Validator.Enumeration[T]): Vector[Sent] =
      enumeration.possibleValues.toVector.map(value => Sent.of(enumeration.encode.flatMap(_(value)).getOrElse(value)))

  final private[registry] case class Parameters(known: Vector[String], open: Parameters.Open)

  private[registry] object Parameters:
    enum Open derives CanEqual:
      case Any, Declared

    def of(declared: Vector[EndpointInput[?]]): Parameters =
      val inputs = declared.flatMap(leaves)
      val open = inputs.collectFirst { case _: EndpointInput.QueryParams[?] => Open.Any }.getOrElse(Open.Declared)
      Parameters(known = inputs.collect { case query: EndpointInput.Query[?] => query.name }.distinct.sorted, open)

    private def leaves(input: EndpointInput[?]): Vector[EndpointInput[?]] = input match
      case EndpointInput.Pair(left, right, _, _) => leaves(left) ++ leaves(right)
      case EndpointIO.Pair(left, right, _, _)    => leaves(left) ++ leaves(right)
      case EndpointInput.MappedPair(pair, _)     => leaves(pair)
      case EndpointIO.MappedPair(pair, _)        => leaves(pair)
      case auth: EndpointInput.Auth[?, ?]        => leaves(auth.input)
      case other                                 => Vector(other)

    def refused(parameters: Parameters, sent: Vector[String]): Option[Problems] = parameters.open match
      case Open.Any      => None
      case Open.Declared =>
        NonEmptyVector
          .from(sent.distinct.filterNot(parameters.known.contains))
          .map(
            _.map(name =>
              Undecodable(
                input = Input.parameter(name),
                failure = Failure.Unasked(parameters.known.map(Sent.said))
              )
            )
          )

  def of(context: DecodeFailureContext): Problems =
    val input = Input.of(context.failingInput)
    val failures = stray(context).getOrElse(Failure.of(context.failure, Sent.from(context)))
    failures.map(failure => Undecodable(input = input, failure = failure))

  private def stray(context: DecodeFailureContext): Option[NonEmptyVector[Failure]] =
    (context.failingInput, context.failure) match
      case (body: EndpointIO.Body[?, ?], DecodeResult.Error(original, json: JsonDecodeException))
          if json.errors.exists(_.msg.startsWith("unexpected field")) =>
        Undeclared
          .in(original, body.codec.schema)
          .flatMap(found => NonEmptyVector.from(found.parted.map(Failure.Stray(_))))
      case _ => None
