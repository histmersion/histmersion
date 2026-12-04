package com.histmersion
package pluginhost

import java.net.URI
import java.security.cert.{CertificateException, X509Certificate}
import java.util.concurrent.atomic.AtomicInteger

class IssuerFetchingTrustSuite extends munit.FunSuite:
  private given CanEqual[URI, URI] = CanEqual.derived

  private def certificate(name: String): X509Certificate =
    IssuerFetchingTrust
      .certificates(getClass.getResourceAsStream(s"/tls/$name").readAllBytes())
      .headOption
      .getOrElse(fail(s"no certificate in $name"))

  private val root = certificate("aia-root.pem")
  private val intermediate = certificate("aia-intermediate.pem")
  private val leaf = certificate("aia-leaf.pem")
  private val aia = URI("http://aia.example/inter.cer")
  private val authType = "ECDHE_RSA"

  private def counted(answer: URI => Option[Array[Byte]]): (IssuerFetchingTrust.Fetch, AtomicInteger) =
    val asked = AtomicInteger(0)
    ((uri: URI) => { asked.incrementAndGet(); answer(uri) }, asked)

  private def refuses(trust: javax.net.ssl.X509TrustManager, chain: X509Certificate*): Boolean =
    scala.util.Try(trust.checkServerTrusted(chain.toArray, authType)).failed.toOption.exists {
      case _: CertificateException => true
      case _                       => false
    }

  test("the AIA extension's caIssuers link is read from the certificate (generated fixture, keytool)"):
    assertEquals(IssuerFetchingTrust.caIssuers(leaf), List(aia))
    assertEquals(IssuerFetchingTrust.caIssuers(root), Nil)
    assertEquals(IssuerFetchingTrust.caIssuers(Array[Byte](0x04, 0x05, 0x30, 0x03, 0x30, 0x01)), Nil)
    assertEquals(IssuerFetchingTrust.caIssuers(Array.emptyByteArray), Nil)

  test("a server that sends only its own certificate: the issuer is fetched once and the chain validates"):
    val roots = OutboundTls.trustManager(List(root))
    assert(refuses(roots, leaf), "the premise: without the intermediate the chain does not validate")
    val (fetch, asked) = counted(uri => Option.when(uri == aia)(intermediate.getEncoded))
    val trust = IssuerFetchingTrust(roots, fetch)
    trust.checkServerTrusted(Array(leaf), authType)
    trust.checkServerTrusted(Array(leaf), authType)
    assertEquals(asked.get, 1)

  test("a server that sends a root but not the intermediate between: the intermediate is fetched"):
    val trust = IssuerFetchingTrust(OutboundTls.trustManager(List(root)), _ => Some(intermediate.getEncoded))
    trust.checkServerTrusted(Array(leaf, root), authType)

  test("what the link gives must be the issuer, and the completed chain must reach a trusted root"):
    val roots = OutboundTls.trustManager(List(root))
    assert(refuses(IssuerFetchingTrust(roots, _ => Some(root.getEncoded)), leaf))
    assert(refuses(IssuerFetchingTrust(roots, _ => Some("not a certificate".getBytes)), leaf))
    assert(refuses(IssuerFetchingTrust(roots, _ => None), leaf))
    assert(refuses(IssuerFetchingTrust(OutboundTls.trustManager(Nil), _ => Some(intermediate.getEncoded)), leaf))

  test("a complete chain is checked without asking, and a certificate without the link is refused unasked"):
    val (fetch, asked) = counted(_ => Some(intermediate.getEncoded))
    val trust = IssuerFetchingTrust(OutboundTls.trustManager(List(root)), fetch)
    trust.checkServerTrusted(Array(leaf, intermediate), authType)
    assert(refuses(IssuerFetchingTrust(OutboundTls.trustManager(Nil), fetch), root))
    assertEquals(asked.get, 0)
