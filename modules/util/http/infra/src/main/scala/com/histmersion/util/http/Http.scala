package com.histmersion.util.http

import com.histmersion.domain.kernel.capability.Io
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.faults.Faults
import com.histmersion.kernel.boundary.http.SecretHeader
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.Content
import java.net.{InetAddress, SocketTimeoutException}
import java.net.http.HttpTimeoutException
import java.util.concurrent.TimeUnit
import scala.concurrent.duration.FiniteDuration
import sttp.client4.{
  asByteArrayAlways,
  asInputStreamAlways,
  basicRequest,
  BackendOptions,
  DefaultSyncBackend,
  Request as WireRequest,
  SyncBackend
}
import sttp.model.{Header as WireHeader, HttpVersion, Method as WireMethod, StatusCode, Uri}

sealed trait Http extends Io:
  def send(request: Request): Either[Problems, Response]
  def download(request: Request, largest: Response.Largest): Either[Problems, Response]
  def addresses(host: Url.Host): Either[Problems, Vector[Address]]

object Http:
  def open[A](client: Client)(work: Http^ ?=> A): A =
    val backend = DefaultSyncBackend(BackendOptions.connectionTimeout(seconds(client.connectTimeout)))
    try work(using Sending(backend, client))
    finally backend.close()

  def scripted(answer: Request -> Either[Problems, Response]): Http =
    Scripted(answer, _ => Right(Vector(Address.of(IArray[Byte](93, -72, -40, 34)))))

  def scripted(
      answer: Request -> Either[Problems, Response],
      resolve: Url.Host -> Either[Problems, Vector[Address]]
  ): Http = Scripted(answer, resolve)

  private def seconds(count: Client.Seconds): FiniteDuration = FiniteDuration(count.count, TimeUnit.SECONDS)

  final private class Sending(backend: SyncBackend, client: Client) extends Http:
    def send(request: Request): Either[Problems, Response] =
      reaching(request)(uri =>
        val answer = prepared(request, uri).response(asByteArrayAlways).send(backend)
        Right(answered(answer.code, answer.headers, IArray.unsafeFromArray(answer.body)))
      )

    def download(request: Request, largest: Response.Largest): Either[Problems, Response] =
      reaching(request)(uri =>
        val answer = prepared(request, uri).response(asInputStreamAlways(largest.read)).send(backend)
        answer.body
          .map(bytes => answered(answer.code, answer.headers, bytes))
          .toRight(NonEmptyVector.one(HttpProblem.Oversized(request.url)))
      )

    private def reaching(request: Request)(exchange: Uri => Either[Problems, Response]): Either[Problems, Response] =
      Uri.parse(request.url.text).toOption.filter(absolute) match
        case None      => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url)))
        case Some(uri) =>
          try exchange(uri)
          catch
            case failure: Exception if timedOut(failure) =>
              Left(NonEmptyVector.one(HttpProblem.TimedOut(request.url, request.timeout.getOrElse(client.readTimeout))))
            case Faults.Caught(fault) => Left(NonEmptyVector.one(HttpProblem.Unreachable(request.url, fault)))

    private def timedOut(failure: Throwable): Boolean = failure match
      case _: HttpTimeoutException | _: SocketTimeoutException => true
      case _                                                   => Option(failure.getCause).exists(timedOut)

    def addresses(host: Url.Host): Either[Problems, Vector[Address]] =
      try
        Right(
          InetAddress
            .getAllByName(host.name)
            .toVector
            .map(found => Address.of(IArray.unsafeFromArray(found.getAddress)))
        )
      catch
        case Faults.Caught(fault) =>
          Left(NonEmptyVector.one(HttpProblem.Unresolved(host, fault)))

    private def absolute(uri: Uri): Boolean =
      uri.scheme.exists(scheme => scheme == "http" || scheme == "https") && uri.host.exists(_.nonEmpty)

    private def prepared(request: Request, uri: Uri): WireRequest[Either[String, String]] =
      val headers = (Header(Header.Name("User-Agent"), Header.Value.of(client.agent.text)) +: request.headers)
        .map(header => WireHeader(header.name.text, header.value.text)) ++
        request.hidden.map(hidden => SecretHeader.revealed(hidden.name, hidden.value))
      val bare = basicRequest
        .method(wire(request.method), uri)
        .headers(headers*)
        .readTimeout(seconds(request.timeout.getOrElse(client.readTimeout)))
        .followRedirects(false)
      val versioned = request.protocol match
        case Client.Protocol.Automatic => bare
        case Client.Protocol.Http1     => bare.httpVersion(HttpVersion.HTTP_1_1)
      request.body.fold(versioned)(content => versioned.body(Array.from(content.toBytes)))

    private def answered(code: StatusCode, headers: Seq[WireHeader], body: IArray[Byte]): Response =
      Response(
        Status.of(code.code),
        headers.map(header => Header(Header.Name.of(header.name), Header.Value.of(header.value))).toVector,
        Content.of(body)
      )

    private def wire(method: Method): WireMethod = method match
      case Method.Get    => WireMethod.GET
      case Method.Head   => WireMethod.HEAD
      case Method.Post   => WireMethod.POST
      case Method.Put    => WireMethod.PUT
      case Method.Patch  => WireMethod.PATCH
      case Method.Delete => WireMethod.DELETE

  final private class Scripted(
      answer: Request -> Either[Problems, Response],
      resolve: Url.Host -> Either[Problems, Vector[Address]]
  ) extends Http:
    def send(request: Request): Either[Problems, Response] = answer(request)

    def download(request: Request, largest: Response.Largest): Either[Problems, Response] =
      answer(request).flatMap(response =>
        if largest.admits(response.body.size) then Right(response)
        else Left(NonEmptyVector.one(HttpProblem.Oversized(request.url)))
      )

    def addresses(host: Url.Host): Either[Problems, Vector[Address]] = resolve(host)
