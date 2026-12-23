package com.histmersion
package util.http.fixtures

import util.http.Status

import java.io.IOException
import java.net.{InetAddress, InetSocketAddress, StandardSocketOptions}
import java.nio.ByteBuffer
import java.nio.channels.{SelectionKey, Selector, SocketChannel}
import java.nio.charset.StandardCharsets.US_ASCII

import scala.annotation.tailrec
import scala.concurrent.duration.FiniteDuration

final case class EndlessUpload(sent: Long, ending: EndlessUpload.Ending) derives CanEqual

object EndlessUpload:
  enum Ending derives CanEqual:
    case Answered(status: Status)
    case PeerClosed
    case Stalled
    case Unstopped

  final case class Plan(
      path: String,
      headers: Vector[(String, String)],
      chunkBytes: Int,
      ceiling: Long,
      stall: FiniteDuration
  )

  def to(port: Int, plan: Plan): EndlessUpload =
    val channel = SocketChannel.open()
    val selector = Selector.open()
    try
      val _ = channel.setOption(StandardSocketOptions.SO_SNDBUF, Int.box(plan.chunkBytes))
      val _ = channel.connect(InetSocketAddress(InetAddress.getLoopbackAddress, port))
      channel.configureBlocking(false)
      val _ = channel.register(selector, SelectionKey.OP_WRITE | SelectionKey.OP_READ)
      val head = ByteBuffer.wrap(requestHead(port, plan).getBytes(US_ASCII))
      val chunk = ByteBuffer.wrap(framed(plan.chunkBytes).getBytes(US_ASCII))
      sending(channel, selector, plan, head = head, chunk = chunk, answer = ByteBuffer.allocate(1024), sent = 0L)
    finally
      selector.close()
      channel.close()

  private def requestHead(port: Int, plan: Plan): String =
    val fields = (("Host", s"127.0.0.1:${port.toString}") +: plan.headers :+ ("Transfer-Encoding", "chunked"))
      .map((name, value) => s"$name: $value\r\n")
      .mkString
    s"POST ${plan.path} HTTP/1.1\r\n$fields\r\n"

  private def framed(chunkBytes: Int): String =
    s"${Integer.toHexString(chunkBytes)}\r\n${"x" * chunkBytes}\r\n"

  @tailrec
  private def sending(
      channel: SocketChannel,
      selector: Selector,
      plan: Plan,
      head: ByteBuffer,
      chunk: ByteBuffer,
      answer: ByteBuffer,
      sent: Long
  ): EndlessUpload =
    if sent >= plan.ceiling then EndlessUpload(sent, Ending.Unstopped)
    else if selector.select(plan.stall.toMillis) == 0 then EndlessUpload(sent, Ending.Stalled)
    else
      val ready = selector.selectedKeys
      val readable = ready.stream.anyMatch(_.isReadable)
      val writable = ready.stream.anyMatch(_.isWritable)
      ready.clear()
      val open = !readable || received(channel, answer)
      (open, answered(answer)) match
        case (false, status)           => EndlessUpload(sent, status.fold(Ending.PeerClosed)(Ending.Answered(_)))
        case (true, Some(status))      => EndlessUpload(sent, Ending.Answered(status))
        case (true, None) if !writable =>
          sending(channel, selector, plan, head = head, chunk = chunk, answer = answer, sent = sent)
        case (true, None) =>
          written(channel, head = head, chunk = chunk) match
            case None           => EndlessUpload(sent, Ending.PeerClosed)
            case Some(finished) =>
              if finished then
                val _ = chunk.rewind()
              val counted = sent + (if finished then plan.chunkBytes else 0)
              sending(channel, selector, plan, head = head, chunk = chunk, answer = answer, sent = counted)

  private def received(channel: SocketChannel, answer: ByteBuffer): Boolean =
    try !answer.hasRemaining || channel.read(answer) >= 0
    catch case _: IOException => false

  private def written(channel: SocketChannel, head: ByteBuffer, chunk: ByteBuffer): Option[Boolean] =
    try
      if head.hasRemaining then
        val _ = channel.write(head)
        Some(false)
      else
        val _ = channel.write(chunk)
        Some(!chunk.hasRemaining)
    catch case _: IOException => None

  private def answered(answer: ByteBuffer): Option[Status] =
    val text = String(answer.array, 0, answer.position, US_ASCII)
    Option
      .when(text.contains("\r\n"))(text.takeWhile(_ != '\r').split(' ').toList)
      .collect { case _ :: code :: _ if code.toIntOption.isDefined => Status.of(code.toInt) }
