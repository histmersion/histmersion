package com.histmersion
package pluginhost

import java.io.ByteArrayInputStream
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.cert.{CertificateException, CertificateFactory, X509Certificate}
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal
import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*
import scala.util.Try

final class IssuerFetchingTrust(delegate: X509TrustManager, fetch: IssuerFetchingTrust.Fetch) extends X509TrustManager:

  private val fetched = ConcurrentHashMap[URI, List[X509Certificate]]()

  def checkClientTrusted(chain: Array[X509Certificate], authType: String): Unit =
    delegate.checkClientTrusted(chain, authType)

  def checkServerTrusted(chain: Array[X509Certificate], authType: String): Unit =
    try delegate.checkServerTrusted(chain, authType)
    catch
      case refused: CertificateException =>
        val anchors = delegate.getAcceptedIssuers.iterator.map(_.getSubjectX500Principal).toSet
        IssuerFetchingTrust.completed(chain.toList, issuersAt, anchors.contains) match
          case Some(path) => delegate.checkServerTrusted(path.toArray, authType)
          case None       => throw refused

  def getAcceptedIssuers: Array[X509Certificate] = delegate.getAcceptedIssuers

  private def issuersAt(uri: URI): List[X509Certificate] =
    fetched.computeIfAbsent(uri, u => fetch(u).fold(Nil)(IssuerFetchingTrust.certificates))

object IssuerFetchingTrust:
  type Fetch = URI => Option[Array[Byte]]

  private given CanEqual[X500Principal, X500Principal] = CanEqual.derived

  private val AuthorityInfoAccess = "1.3.6.1.5.5.7.1.1"
  private val CaIssuers = Array[Byte](0x2b, 0x06, 0x01, 0x05, 0x05, 0x07, 0x30, 0x02)
  private val MostAdded = 4

  def completed(
      chain: List[X509Certificate],
      issuersAt: URI => List[X509Certificate],
      anchored: X500Principal => Boolean
  ): Option[List[X509Certificate]] =
    @tailrec
    def loop(path: List[X509Certificate], added: Int): Option[List[X509Certificate]] =
      val last = path.last
      val selfIssued = last.getSubjectX500Principal == last.getIssuerX500Principal
      if selfIssued || anchored(last.getIssuerX500Principal) || added >= MostAdded then
        Option.when(added > 0)(path)
      else
        chain.find(c => !path.contains(c) && issued(last, c)) match
          case Some(sent) => loop(path :+ sent, added)
          case None       =>
            caIssuers(last).iterator.flatMap(issuersAt).find(issued(last, _)) match
              case Some(fetched) => loop(path :+ fetched, added + 1)
              case None          => Option.when(added > 0)(path)
    chain.headOption.flatMap(leaf => loop(List(leaf), 0))

  def issued(cert: X509Certificate, by: X509Certificate): Boolean =
    cert.getIssuerX500Principal == by.getSubjectX500Principal && Try(cert.verify(by.getPublicKey)).isSuccess

  def caIssuers(cert: X509Certificate): List[URI] =
    Option(cert.getExtensionValue(AuthorityInfoAccess)).toList.flatMap(caIssuers)

  def caIssuers(extension: Array[Byte]): List[URI] =
    (for
      octets <- Der.read(extension, 0).filter(_.tag == Der.OctetString)
      access <- Der.read(octets.content, 0).filter(_.tag == Der.Sequence)
    yield Der.all(access.content).flatMap { description =>
      Der.all(description.content) match
        case method :: location :: Nil
            if method.tag == Der.ObjectId && method.content.sameElements(CaIssuers) && location.tag == Der.Uri =>
          Try(URI(String(location.content, StandardCharsets.US_ASCII))).toOption
            .filter(u => u.getScheme == "http" || u.getScheme == "https")
        case _ => None
    }).getOrElse(Nil)

  def certificates(bytes: Array[Byte]): List[X509Certificate] =
    Try(CertificateFactory.getInstance("X.509").generateCertificates(ByteArrayInputStream(bytes)).asScala.toList)
      .getOrElse(Nil)
      .collect { case c: X509Certificate => c }

  final case class Der(tag: Int, content: Array[Byte], next: Int)

  object Der:
    val OctetString = 0x04
    val Sequence = 0x30
    val ObjectId = 0x06
    val Uri = 0x86

    def read(bytes: Array[Byte], at: Int): Option[Der] =
      if at + 2 > bytes.length then None
      else
        val tag = bytes(at) & 0xff
        val first = bytes(at + 1) & 0xff
        val (length, start) =
          if first < 0x80 then (first, at + 2)
          else
            val octets = first & 0x7f
            if octets == 0 || octets > 3 || at + 2 + octets > bytes.length then (-1, at)
            else ((0 until octets).foldLeft(0)((n, i) => (n << 8) | (bytes(at + 2 + i) & 0xff)), at + 2 + octets)
        Option.when(length >= 0 && start + length <= bytes.length)(
          Der(tag, bytes.slice(start, start + length), start + length)
        )

    def all(bytes: Array[Byte]): List[Der] =
      @tailrec
      def loop(at: Int, found: List[Der]): List[Der] =
        read(bytes, at) match
          case Some(d) if d.next > at => loop(d.next, d :: found)
          case _                      => found.reverse
      loop(0, Nil)
