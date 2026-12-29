package com.histmersion
package server

import util.runtime.Scope
import util.settings.Access

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.{AnyEndpoint, DecodeResult, EndpointInput, EndpointIO, Validator}
import sttp.tapir.server.netty.sync.NettySyncServer

final class UnknownParameterSuite extends FunSuite:
  private val reference = "histmersion { server { port = 8000 } }"

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def stray: String = "zzUnknown"

  private def candidates(validator: Validator[?]): Vector[String] =
    enumerated(validator) ++ Vector(
      "1",
      "zz",
      "zq1990_walls",
      "0190a8e2-0000-7000-8000-000000000001",
      "https://x.test/"
    )

  private def required(endpoint: AnyEndpoint): Vector[(String, String)] =
    (leaves(endpoint.securityInput) ++ leaves(endpoint.input)).collect {
      case query: EndpointInput.Query[?] if !query.codec.schema.isOptional =>
        query.name -> candidates(query.codec.schema.validator)
          .find(text =>
            query.codec.decode(List(text)) match
              case DecodeResult.Value(_) => true
              case _                     => false
          )
          .getOrElse("1")
    }

  private def enumerated(validator: Validator[?]): Vector[String] = validator match
    case enumeration: Validator.Enumeration[?] =>
      enumeration.possibleValues.toVector.map(value => enumeration.encode.flatMap(_(value)).getOrElse(value).toString)
    case Validator.All(validators)    => validators.toVector.flatMap(enumerated)
    case Validator.Any(validators)    => validators.toVector.flatMap(enumerated)
    case Validator.Mapped(wrapped, _) => enumerated(wrapped)
    case _                            => Vector.empty

  private def sample(capture: EndpointInput.PathCapture[?]): String =
    candidates(capture.codec.schema.validator)
      .find(text =>
        capture.codec.decode(text) match
          case DecodeResult.Value(_) => true
          case _                     => false
      )
      .getOrElse("zz")

  private def leaves(input: EndpointInput[?]): Vector[EndpointInput[?]] = input match
    case EndpointInput.Pair(left, right, _, _) => leaves(left) ++ leaves(right)
    case EndpointIO.Pair(left, right, _, _)    => leaves(left) ++ leaves(right)
    case EndpointInput.MappedPair(pair, _)     => leaves(pair)
    case EndpointIO.MappedPair(pair, _)        => leaves(pair)
    case auth: EndpointInput.Auth[?, ?]        => leaves(auth.input)
    case other                                 => Vector(other)

  private def path(endpoint: AnyEndpoint): Vector[String] =
    (leaves(endpoint.securityInput) ++ leaves(endpoint.input)).collect {
      case EndpointInput.FixedPath(segment, _, _) => segment
      case capture: EndpointInput.PathCapture[?]  => sample(capture)
    }

  test("every REST operation refuses a query parameter it does not take, with 400 naming it"):
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
    val options = composition.options
    val served = composition.served.toList
    val routes = composition.references.flatMap(_.endpoint)
    assert(routes.size > 200, routes.size.toString)
    val refused = Scope.supervised {
      val server = NettySyncServer(options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(served).start())
      val backend = DefaultSyncBackend()
      try
        routes.flatMap { endpoint =>
          val uri = Uri("127.0.0.1", binding.port)
            .scheme("http")
            .addPath(path(endpoint))
            .addParams(required(endpoint)*)
            .addParam(stray, "1")
          val method = endpoint.method.getOrElse(Method.GET)
          val answer = basicRequest.method(method, uri).send(backend)
          val body = answer.body.fold(identity, identity)
          Option.unless(answer.code.code == 400 && body.contains(stray))(
            s"${method.method} ${uri.toString} answered ${answer.code.code}: ${body.take(160)}"
          )
        }
      finally backend.close()
    }
    assertEquals(refused, Vector.empty, refused.mkString("\n"))
