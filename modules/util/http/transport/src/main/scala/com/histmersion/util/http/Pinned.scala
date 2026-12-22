package com.histmersion
package util.http

import domain.kernel.problem.Problems
import kernel.boundary.faults.Faults
import kernel.boundary.http.{SecretHeader, SecretQuery}
import util.nonempty.NonEmptyVector
import util.storage.{Content, Files}

import java.io.{BufferedInputStream, ByteArrayOutputStream, EOFException, InputStream}
import java.lang.Long as JavaLong
import java.net.{InetAddress, InetSocketAddress, ProtocolException, Socket, URI, URISyntaxException}
import java.nio.charset.StandardCharsets
import java.util.{List as JavaList, Locale}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicLong}
import javax.net.ssl.{SNIHostName, SSLException, SSLSocket, SSLSocketFactory}

import scala.annotation.tailrec
import scala.util.Using

final private[http] class Pinned(client: Client, tls: SSLSocketFactory):
  def stream(
      request: Request,
      at: Address,
      largest: Response.Largest,
      consumer: Response.Consumer^
  ): Either[Problems, Unit] =
    Pinned.Target.of(request.url).flatMap(target => Pinned.head(request, target, client).map(target -> _)) match
      case None                 => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url)))
      case Some((target, head)) =>
        try
          Using.resource(Socket()) { plain =>
            plain.connect(
              InetSocketAddress(
                InetAddress.getByAddress(target.host, Pinned.buffered(at.octets.iterator).toByteArray),
                target.port
              ),
              Pinned.millis(client.connectTimeout)
            )
            plain.setSoTimeout(Pinned.readTimeoutMillis(client = client, request = request))
            def receive(socket: Socket): Either[Problems, Unit] =
              val output = socket.getOutputStream
              output.write(head.getBytes(StandardCharsets.UTF_8))
              request.body.foreach(content => output.write(Pinned.buffered(content.toBytes.iterator).toByteArray))
              output.flush()
              Pinned.streamAnswer(
                BufferedInputStream(socket.getInputStream),
                request,
                largest,
                client.streaming,
                consumer
              )
            target.transport match
              case Url.Transport.Http  => receive(plain)
              case Url.Transport.Https => Using.resource(secured(plain, target))(receive)
          }
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(HttpProblem.Unreachable(request.url, fault)))

  def exchange(request: Request, at: Address, largest: Response.Largest): Either[Problems, Response] =
    Pinned.Target.of(request.url).flatMap(target => Pinned.head(request, target, client).map(target -> _)) match
      case None                 => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url)))
      case Some((target, head)) =>
        try
          Using.resource(Socket()) { plain =>
            plain.connect(
              InetSocketAddress(
                InetAddress.getByAddress(target.host, Pinned.buffered(at.octets.iterator).toByteArray),
                target.port
              ),
              Pinned.millis(client.connectTimeout)
            )
            plain.setSoTimeout(Pinned.readTimeoutMillis(client = client, request = request))
            val answer = target.transport match
              case Url.Transport.Http  => Pinned.exchanged(plain, head, request, largest.bytes)
              case Url.Transport.Https =>
                Using.resource(secured(plain, target))(Pinned.exchanged(_, head, request, largest.bytes))
            answer.toRight(NonEmptyVector.one(HttpProblem.Oversized(request.url)))
          }
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(HttpProblem.Unreachable(request.url, fault)))

  private def secured(plain: Socket, target: Pinned.Target): SSLSocket =
    tls.createSocket(plain, target.host, target.port, true) match
      case secure: SSLSocket =>
        val parameters = secure.getSSLParameters
        parameters.setEndpointIdentificationAlgorithm("HTTPS")
        if !Pinned.literal(target.host) then parameters.setServerNames(JavaList.of(SNIHostName(target.host)))
        secure.setSSLParameters(parameters)
        secure.startHandshake()
        secure
      case other =>
        other.close()
        throw SSLException("the TLS socket factory answered a plain socket")

object Pinned:
  private[http] def buffered(source: IterableOnce[Byte]^): ByteArrayOutputStream =
    val output = ByteArrayOutputStream()
    source.iterator.foreach(byte => output.write(byte.toInt))
    output

  private enum Framing derives CanEqual:
    case Sized, Chunked, Closed

  private[http] def streamAnswer(
      input: InputStream,
      request: Request,
      largest: Response.Largest,
      streaming: Client.Streaming,
      consumer: Response.Consumer^
  ): Either[Problems, Unit] =
    val oversized = NonEmptyVector.one(HttpProblem.Oversized(request.url))
    finalHead(input, streaming.headBytes.count).toRight(oversized).flatMap { head =>
      val status: Status = head._1
      val headers: Vector[Header] = head._2
      val bodiless = request.method == Method.Head || status == Status(204) || status == Status(304) ||
        status.family == Status.Family.Informational
      val codings = field(headers, "Transfer-Encoding").flatMap(_.split(',')).map(_.trim.toLowerCase(Locale.ROOT))
      val lengths = field(headers, "Content-Length").distinct
      val (framing, count) =
        if bodiless then (Framing.Sized, 0L)
        else if codings.lastOption.contains("chunked") then (Framing.Chunked, 0L)
        else if codings.nonEmpty || lengths.isEmpty then (Framing.Closed, 0L)
        else if lengths.size == 1 then (Framing.Sized, length(lengths.head))
        else throw ProtocolException("the answer names two lengths")
      if count > largest.streamBytes then Left(oversized)
      else
        val remaining = AtomicLong(count)
        val budget = AtomicLong(largest.streamBytes)
        val ended = AtomicBoolean(false)
        val suffix = AtomicBoolean(false)
        val chunks = new Files.Chunks:
          def next(): Either[Problems, Option[Content]] =
            if ended.get() then Right(None)
            else
              if framing == Framing.Chunked && remaining.get() == 0L then
                if suffix.getAndSet(false) then
                  line(input, ByteArrayOutputStream(), streaming.headBytes.count) match
                    case Some(("", _)) => ()
                    case _             => throw ProtocolException("a chunk runs past its size")
                val size =
                  line(input, ByteArrayOutputStream(), streaming.headBytes.count).map((text, _) => chunkSize(text))
                size match
                  case None     => throw ProtocolException("the chunk head is too large")
                  case Some(0L) =>
                    if lines(input, Vector.empty, streaming.headBytes.count).isEmpty then
                      throw ProtocolException("the trailers are too large")
                    ended.set(true)
                  case Some(value) =>
                    remaining.set(value)
                    suffix.set(true)
              if ended.get() then Right(None)
              else if framing != Framing.Closed && remaining.get() > budget.get() then Left(oversized)
              else if framing != Framing.Closed && remaining.get() == 0L then
                ended.set(true)
                Right(None)
              else
                val limit = if framing == Framing.Closed then
                  (budget.get().min(streaming.chunkBytes.count.toLong - 1L) + 1L).toInt
                else remaining.get().min(streaming.chunkBytes.count.toLong).toInt
                val bytes = input.readNBytes(limit)
                if bytes.length.toLong > budget.get() then Left(oversized)
                else if bytes.length < limit && framing != Framing.Closed then
                  throw EOFException("the answer ended before its length")
                else
                  val _ = budget.addAndGet(-bytes.length.toLong)
                  if framing != Framing.Closed then
                    val _ = remaining.addAndGet(-bytes.length.toLong)
                  if bytes.isEmpty then ended.set(true)
                  Right(Option.when(bytes.nonEmpty)(Content.from(bytes.iterator)))
        consumer.consume(Response(status, headers, Content.utf8("")), chunks)
    }

  final private case class Target(
      transport: Url.Transport,
      host: String,
      port: Int,
      authority: String,
      path: String
  )

  private object Target:
    def of(url: Url): Option[Target] =
      try
        val uri = URI(url.text)
        for
          transport <- url.transport
          host <- Option(uri.getHost).filter(_.nonEmpty)
        yield
          val explicit = Option.when(uri.getPort >= 0)(uri.getPort)
          val port = explicit.getOrElse(transport match
            case Url.Transport.Https => 443
            case Url.Transport.Http  => 80)
          val path = Option(uri.getRawPath).filter(_.nonEmpty).getOrElse("/") +
            Option(uri.getRawQuery).fold("")(query => s"?$query")
          Target(
            transport,
            host = host,
            port,
            authority = explicit.fold(host)(number => s"$host:${number.toString}"),
            path = path
          )
      catch case _: URISyntaxException => None

  private def reserved: Vector[Header.Name] =
    Vector(
      Header.Name("Host"),
      Header.Name("Content-Length"),
      Header.Name("Transfer-Encoding"),
      Header.Name("Connection")
    )

  private def head(request: Request, target: Target, client: Client): Option[String] =
    val own = request.headers.map(_.name) ++ request.hidden.map(_.name)
    val fields =
      Vector(
        "Host" -> target.authority,
        "User-Agent" -> client.agent.text,
        "Accept-Encoding" -> "identity",
        "Connection" -> "close"
      ) ++
        request.headers.map(header => header.name.text -> header.value.text) ++
        request.hidden
          .map(hidden => SecretHeader.revealed(hidden.name, hidden.value))
          .map(wire => wire.name -> wire.value) ++
        request.body.map(content => "Content-Length" -> content.size.toString)
    val clashing = own.exists(name => reserved.exists(_.sameAs(name) == Header.Match.Same))
    val broken = fields.exists((name, value) => !token(name) || value.exists(lineBreak))
    val query = request.parameters.map(parameter => SecretQuery.encoded(parameter.name, parameter.value))
    val path =
      if query.isEmpty then target.path
      else target.path + (if target.path.contains('?') then "&" else "?") + query.mkString("&")
    Option.unless(clashing || broken)(
      (s"${verb(request.method)} $path HTTP/1.1\r\n" +
        fields.map((name, value) => s"$name: $value\r\n").mkString + "\r\n")
    )

  private def token(name: String): Boolean =
    name.nonEmpty && name.forall(character => !lineBreak(character) && !character.isWhitespace && character != ':')

  private def lineBreak(character: Char): Boolean = character == '\r' || character == '\n'

  private def verb(method: Method): String = method match
    case Method.Get    => "GET"
    case Method.Head   => "HEAD"
    case Method.Post   => "POST"
    case Method.Put    => "PUT"
    case Method.Patch  => "PATCH"
    case Method.Delete => "DELETE"

  private def literal(host: String): Boolean = host.contains(':') || host.forall(c => c.isDigit || c == '.')

  private def millis(seconds: Client.Seconds): Int = (BigInt(seconds.count) * 1000L).min(BigInt(Int.MaxValue)).toInt

  private[http] def readTimeoutMillis(client: Client, request: Request): Int =
    millis(request.timeout.getOrElse(client.readTimeout))

  private def exchanged(socket: Socket, head: String, request: Request, room: Long): Option[Response] =
    val output = socket.getOutputStream
    output.write(head.getBytes(StandardCharsets.UTF_8))
    request.body.foreach(content => output.write(buffered(content.toBytes.iterator).toByteArray))
    output.flush()
    answer(BufferedInputStream(socket.getInputStream), request.method, room)

  private[http] def answer(input: InputStream, method: Method, room: Long): Option[Response] =
    finalHead(input, room).flatMap(head =>
      val status: Status = head._1
      val headers: Vector[Header] = head._2
      body(input, method, status, headers, room).map(bytes => Response(status, headers, Content.from(bytes.iterator)))
    )

  @tailrec private def finalHead(input: InputStream, room: Long): Option[(Status, Vector[Header])] =
    lines(input, Vector.empty, room) match
      case None                => None
      case Some((found, left)) =>
        val status = statusOf(found.headOption.getOrElse(throw ProtocolException("the answer has no status line")))
        if status.family == Status.Family.Informational && status != Status(101) then finalHead(input, left)
        else Some((status, found.drop(1).flatMap(header)))

  @tailrec private def lines(input: InputStream, kept: Vector[String], room: Long): Option[(Vector[String], Long)] =
    line(input, ByteArrayOutputStream(), room) match
      case None               => None
      case Some(("", left))   => Some((kept, left))
      case Some((text, left)) => lines(input, kept :+ text, left)

  @tailrec private def line(input: InputStream, kept: ByteArrayOutputStream, room: Long): Option[(String, Long)] =
    if room <= 0L then None
    else
      val next = input.read()
      if next < 0 then throw EOFException("the answer ended inside its head")
      else if next == '\n'.toInt then
        Some((String(kept.toByteArray, StandardCharsets.ISO_8859_1).stripSuffix("\r"), room - 1L))
      else
        kept.write(next)
        line(input, kept, room - 1L)

  private def statusOf(line: String): Status =
    line.split(' ').toVector match
      case version +: code +: _ if version.startsWith("HTTP/1.") && code.length == 3 && code.forall(_.isDigit) =>
        Status.of(code.toInt)
      case _ => throw ProtocolException("the answer's status line is malformed")

  private def header(line: String): Option[Header] =
    val colon = line.indexOf(':')
    Option.when(colon > 0 && !line.head.isWhitespace)(
      Header(Header.Name.of(line.take(colon).trim), Header.Value.of(line.drop(colon + 1).trim))
    )

  private def field(headers: Vector[Header], name: String): Vector[String] =
    headers.filter(_.name.sameAs(Header.Name.of(name)) == Header.Match.Same).map(_.value.text)

  private def body(
      input: InputStream,
      method: Method,
      status: Status,
      headers: Vector[Header],
      room: Long
  ): Option[Array[Byte]] =
    val bodiless = method == Method.Head || status == Status(204) || status == Status(304) ||
      status.family == Status.Family.Informational
    val codings = field(headers, "Transfer-Encoding").flatMap(_.split(',')).map(_.trim.toLowerCase(Locale.ROOT))
    if bodiless then Some(Array.emptyByteArray)
    else if codings.lastOption.contains("chunked") then chunks(input, ByteArrayOutputStream(), room)
    else if codings.nonEmpty then upToClose(input, room)
    else
      field(headers, "Content-Length").distinct match
        case Vector()     => upToClose(input, room)
        case Vector(text) => sized(input, size = length(text), room = room)
        case _            => throw ProtocolException("the answer names two lengths")

  private def length(text: String): Long =
    text.toLongOption.filter(_ >= 0L).getOrElse(throw ProtocolException("the answer's length is malformed"))

  private def sized(input: InputStream, size: Long, room: Long): Option[Array[Byte]] =
    if size > room then None
    else
      val bytes = input.readNBytes(size.toInt)
      if bytes.length.toLong < size then throw EOFException("the answer ended before its length") else Some(bytes)

  private def upToClose(input: InputStream, room: Long): Option[Array[Byte]] =
    val bytes = input.readNBytes((room.min(Int.MaxValue.toLong - 1L) + 1L).toInt)
    Option.when(bytes.length.toLong <= room)(bytes)

  @tailrec private def chunks(input: InputStream, kept: ByteArrayOutputStream, room: Long): Option[Array[Byte]] =
    line(input, ByteArrayOutputStream(), room) match
      case None               => None
      case Some((text, left)) =>
        val size = chunkSize(text)
        if size == 0L then lines(input, Vector.empty, left).map(_ => kept.toByteArray)
        else if size > left then None
        else
          val bytes = input.readNBytes(size.toInt)
          if bytes.length.toLong < size then throw EOFException("the answer ended inside a chunk")
          kept.write(bytes)
          line(input, ByteArrayOutputStream(), left - size) match
            case None              => None
            case Some(("", after)) => chunks(input, kept, after)
            case Some((_, _))      => throw ProtocolException("a chunk runs past its size")

  private def chunkSize(line: String): Long =
    val digits = line.takeWhile(_ != ';').trim
    val size =
      if digits.nonEmpty && digits.forall(Character.digit(_, 16) >= 0) && digits.length <= 15 then
        JavaLong.parseLong(digits, 16)
      else -1L
    if size < 0L then throw ProtocolException("a chunk's size is malformed") else size
