package com.histmersion
package util.http

import domain.kernel.capability.Io
import domain.kernel.problem.Problems
import kernel.boundary.faults.Faults
import kernel.boundary.http.{SecretHeader, SecretQuery}
import util.nonempty.NonEmptyVector
import util.storage.Content
import util.storage.Files

import sttp.client4.{asByteArrayAlways, basicRequest, SyncBackend}
import sttp.client4.httpclient.HttpClientSyncBackend
import sttp.model.{Header as WireHeader, HttpVersion, Method as WireMethod, Uri}

import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.http.HttpClient
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.{SSLContext, SSLSocketFactory}

import scala.concurrent.duration.FiniteDuration

sealed trait Http extends Io:
  def send(request: Request): Either[Problems, Response]
  def download(request: Request, at: Address, largest: Response.Largest): Either[Problems, Response]
  def stream(
      request: Request,
      at: Address,
      largest: Response.Largest,
      consumer: Response.Consumer^
  ): Either[Problems, Unit]
  def addresses(host: Url.Host): Either[Problems, Vector[Address]]

object Http:
  def open[A](client: Client)(work: Http^ ?=> A): A = open(client, SSLContext.getDefault.getSocketFactory)(work)

  private[http] def open[A](client: Client, tls: SSLSocketFactory)(work: Http^ ?=> A): A =
    val wire = HttpClient
      .newBuilder()
      .version(HttpClient.Version.HTTP_1_1)
      .connectTimeout(Duration.ofSeconds(client.connectTimeout.count))
      .build()
    val backend = HttpClientSyncBackend.usingClient(wire)
    try work(using Sending(backend, client, Pinned(client, tls)))
    finally
      backend.close()
      wire.close()

  def scripted(answer: Request -> Either[Problems, Response]): Http =
    Scripted(answer, _ => Right(Vector(Address.of(Vector[Byte](93, -72, -40, 34)))), (request, _, _) => answer(request))

  def scripted(
      answer: Request -> Either[Problems, Response],
      resolve: Url.Host -> Either[Problems, Vector[Address]]
  ): Http = Scripted(answer, resolve, (request, _, _) => answer(request))

  def scripted(
      answer: Request -> Either[Problems, Response],
      resolve: Url.Host -> Either[Problems, Vector[Address]],
      download: (Request, Address, Response.Largest) -> Either[Problems, Response]
  ): Http = Scripted(answer, resolve, download)

  private def seconds(count: Client.Seconds): FiniteDuration = FiniteDuration(count.count, TimeUnit.SECONDS)

  final private class Sending(backend: SyncBackend, client: Client, pinned: Pinned) extends Http:
    def send(request: Request): Either[Problems, Response] =
      Uri.parse(request.url.text).toOption.filter(absolute) match
        case None      => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url)))
        case Some(uri) =>
          try Right(sent(request, uri))
          catch
            case failure: Exception if timedOut(failure) =>
              Left(NonEmptyVector.one(HttpProblem.TimedOut(request.url, request.timeout.getOrElse(client.readTimeout))))
            case Faults.Caught(fault) => Left(NonEmptyVector.one(HttpProblem.Unreachable(request.url, fault)))

    private def timedOut(failure: Throwable): Boolean = failure match
      case _: HttpTimeoutException | _: SocketTimeoutException => true
      case _                                                   => Option(failure.getCause).exists(timedOut)

    def download(request: Request, at: Address, largest: Response.Largest): Either[Problems, Response] =
      pinned.exchange(request, at, largest)

    def stream(
        request: Request,
        at: Address,
        largest: Response.Largest,
        consumer: Response.Consumer^
    ): Either[Problems, Unit] =
      pinned.stream(request, at, largest, consumer)

    def addresses(host: Url.Host): Either[Problems, Vector[Address]] =
      try
        Right(
          InetAddress
            .getAllByName(host.name)
            .toVector
            .map(found => Address.of(found.getAddress.toVector))
        )
      catch
        case Faults.Caught(fault) =>
          Left(NonEmptyVector.one(HttpProblem.Unresolved(host, fault)))

    private def absolute(uri: Uri): Boolean =
      uri.scheme.exists(scheme => scheme == "http" || scheme == "https") && uri.host.exists(_.nonEmpty)

    private def sent(request: Request, uri: Uri): Response =
      val headers = (Header(Header.Name("User-Agent"), Header.Value.of(client.agent.text)) +: request.headers)
        .map(header => WireHeader(header.name.text, header.value.text)) ++
        request.hidden.map(hidden => SecretHeader.revealed(hidden.name, hidden.value))
      val target =
        uri.addParams(request.parameters.map(parameter => SecretQuery.revealed(parameter.name, parameter.value))*)
      val prepared = basicRequest
        .method(wire(request.method), target)
        .headers(headers*)
        .readTimeout(seconds(request.timeout.getOrElse(client.readTimeout)))
        .followRedirects(false)
        .response(asByteArrayAlways)
      val versioned = request.protocol match
        case Client.Protocol.Automatic => prepared
        case Client.Protocol.Http1     => prepared.httpVersion(HttpVersion.HTTP_1_1)
      val answer = request.body
        .fold(versioned) { content =>
          versioned.body(Pinned.buffered(content.toBytes.iterator).toByteArray)
        }
        .send(backend)
      Response(
        Status.of(answer.code.code),
        answer.headers.map(header => Header(Header.Name.of(header.name), Header.Value.of(header.value))).toVector,
        Content.from(answer.body.iterator)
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
      resolve: Url.Host -> Either[Problems, Vector[Address]],
      fetched: (Request, Address, Response.Largest) -> Either[Problems, Response]
  ) extends Http:
    def send(request: Request): Either[Problems, Response] = answer(request)

    def download(request: Request, at: Address, largest: Response.Largest): Either[Problems, Response] =
      fetched(request, at, largest).flatMap(response =>
        if largest.admits(response.body.size) then Right(response)
        else Left(NonEmptyVector.one(HttpProblem.Oversized(request.url)))
      )

    def addresses(host: Url.Host): Either[Problems, Vector[Address]] = resolve(host)

    def stream(
        request: Request,
        at: Address,
        largest: Response.Largest,
        consumer: Response.Consumer^
    ): Either[Problems, Unit] =
      download(request, at, largest).flatMap { response =>
        val remaining = AtomicReference[Option[Content]](Some(response.body))
        val chunks = new Files.Chunks:
          def next(): Either[Problems, Option[Content]] =
            Right(remaining.getAndSet(None))
        consumer.consume(Response(response.status, response.headers, Content.utf8("")), chunks)
      }
