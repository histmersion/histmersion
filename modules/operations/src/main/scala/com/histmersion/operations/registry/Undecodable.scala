package com.histmersion.operations.registry

import com.histmersion.domain.kernel.problem.{Outcome, Problem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{DecodeResult, EndpointInput, EndpointIO}

final case class Undecodable(input: Undecodable.Input, failure: Undecodable.Failure) extends Problem derives CanEqual:
  def outcome: Outcome = Outcome.Usage

object Undecodable:
  type Input = Input.T
  object Input extends Newtype[String, Pure]:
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

  enum Failure derives CanEqual:
    case Missing, Repeated, Mismatched, Unreadable, Invalid

  object Failure:
    def of(failure: DecodeResult.Failure): Failure = failure match
      case DecodeResult.Missing         => Missing
      case DecodeResult.Multiple(_)     => Repeated
      case DecodeResult.Mismatch(_, _)  => Mismatched
      case DecodeResult.Error(_, _)     => Unreadable
      case DecodeResult.InvalidValue(_) => Invalid

  def of(input: EndpointInput[?], failure: DecodeResult.Failure): Problems =
    NonEmptyVector.one(Undecodable(Input.of(input), Failure.of(failure)))
