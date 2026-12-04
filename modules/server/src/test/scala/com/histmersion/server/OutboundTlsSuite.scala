package com.histmersion
package server

import com.histmersion.testsupport.ComparedByValue.given

import hearth.kindlings.optics.syntax.*

import com.histmersion.pluginhost.OutboundTls

import com.histmersion.config.{AppConfig, TlsConfig}
import com.histmersion.domain.HttpPolicy
import com.histmersion.domain.library.acquisition.SttpHttp

import java.nio.file.{Files, Path}
import java.security.cert.{CertificateFactory, CertPathValidator, PKIXParameters, TrustAnchor, X509Certificate}
import scala.jdk.CollectionConverters.*
import com.histmersion.pluginhost.PolicyHttp
import com.histmersion.domain.library.acquisition.Http
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class OutboundTlsSuite extends munit.FunSuite:
  private given CanEqual[X509Certificate, X509Certificate] = CanEqual.derived

  private def resource(name: String): String =
    new String(getClass.getResourceAsStream(s"/tls/$name").readAllBytes(), "US-ASCII")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val rootPem = HttpPolicy.PemText(resource("harica-tls-rsa-root-2021.pem"))
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val intermediatePem = HttpPolicy.PemText(resource("geant-tls-rsa-1.pem"))

  private val noFetch = TlsConfig.FetchMissingIntermediates(false)

  private def subject(c: X509Certificate) = c.getSubjectX500Principal.getName

  private def validates(roots: Array[X509Certificate], cert: X509Certificate): Boolean =
    val params = new PKIXParameters(roots.map(r => new TrustAnchor(r, null)).toSet.asJava)
    params.setRevocationEnabled(false)
    val path = CertificateFactory.getInstance("X.509").generateCertPath(List(cert).asJava)
    scala.util.Try(CertPathValidator.getInstance("PKIX").validate(path, params)).isSuccess

  test("PEM blocks parse into certificates; junk around them is skipped"):
    val cs =
      OutboundTls.certificates(HttpPolicy.PemText("keychain: \"/x\"\n" + rootPem + "\nnot a cert\n" + intermediatePem))
    assertEquals(
      cs.map(subject).map(_.takeWhile(_ != ',')),
      List("CN=HARICA TLS RSA Root CA 2021", "CN=GEANT TLS RSA 1")
    )
    assertEquals(
      OutboundTls.certificates(
        HttpPolicy.PemText("-----BEGIN CERTIFICATE-----\nnot base64!\n-----END CERTIFICATE-----")
      ),
      Nil
    )

  test("the merged store keeps every JDK root and adds the extra one; the chain then validates"):
    val root = OutboundTls.certificates(rootPem).head
    val inter = OutboundTls.certificates(intermediatePem).head
    val jdk = OutboundTls.trustManager(Nil).getAcceptedIssuers
    val more = OutboundTls.trustManager(List(root)).getAcceptedIssuers
    assert(!jdk.exists(_ == root), "the premise: the JDK does not ship HARICA TLS RSA Root CA 2021")
    assertEquals(more.length, jdk.length + 1)
    assert(jdk.forall(c => more.contains(c)), "no JDK root is lost")
    assert(!validates(jdk, inter), "with the JDK's roots the intermediate does not chain")
    assert(validates(more, inter), "with the added root it does")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val keychainOut = rootPem.value
  private def fakeRun(seen: collection.mutable.Buffer[List[String]]): OutboundTls.Run = cmd =>
    seen += cmd
    Right(keychainOut)

  test("system trust on macOS reads the system keychains with `security`"):
    val seen = collection.mutable.Buffer.empty[List[String]]
    val got = OutboundTls.configure(
      TlsConfig(
        systemTrust = TlsConfig.SystemTrust(true),
        extraCaFile = TlsConfig.ExtraCaFile(""),
        fetchMissingIntermediates = TlsConfig.FetchMissingIntermediates(false)
      ),
      HttpPolicy.OsName("Mac OS X"),
      fakeRun(seen),
      present = _ => true
    )
    val (_, line) = got.getOrElse(fail("configured"))
    assertEquals(seen.headOption.map(_.take(4)), Some(List("/usr/bin/security", "find-certificate", "-a", "-p")))
    assert(line.value.contains("macOS system keychains: 1 root(s)"), line)

  test("an extra PEM file adds its roots; an unreadable one is named and the JDK's roots stay"):
    val dir = Files.createTempDirectory("tls")
    val pem = dir.resolve("extra.pem")
    Files.writeString(pem, rootPem.value)
    val (_, ok) = OutboundTls
      .configure(
        TlsConfig(TlsConfig.SystemTrust(false), TlsConfig.ExtraCaFile(pem.toString), noFetch),
        HttpPolicy.OsName("Linux")
      )
      .getOrElse(fail("configured"))
    assert(ok.value.contains(s"$pem: 1 root(s)"), ok)
    val missing = TlsConfig.ExtraCaFile(dir.resolve("nope.pem").toString)
    val (_, bad) = OutboundTls
      .configure(TlsConfig(TlsConfig.SystemTrust(false), missing, noFetch), HttpPolicy.OsName("Linux"))
      .getOrElse(fail("configured"))
    assert(bad.value.contains(s"$missing: NOT used"), bad)
    val empty = dir.resolve("empty.pem")
    Files.writeString(empty, "nothing here")
    val (_, none) = OutboundTls
      .configure(
        TlsConfig(TlsConfig.SystemTrust(false), TlsConfig.ExtraCaFile(empty.toString), noFetch),
        HttpPolicy.OsName("Linux")
      )
      .getOrElse(fail("configured"))
    assert(none.value.contains(s"the text data at $empty cannot be decoded"), none)

  test("by default the JDK's roots alone, with missing intermediates fetched; nothing asked, no custom context"):
    val cfg = AppConfig.load().acquire.tls
    assertEquals((cfg.systemTrust, cfg.extraCa, cfg.fetchMissingIntermediates), (false, None, true))
    val (_, line) = OutboundTls.configure(cfg).getOrElse(fail("configured"))
    assertEquals(
      line.value,
      "acquire TLS trusts the JDK's roots + missing intermediates fetched from the certificate's AIA link"
    )
    assertEquals(OutboundTls.configure(cfg.modify(_.fetchMissingIntermediates).setTo(noFetch)), None)

  test("a Linux bundle that is missing is reported, not fatal"):
    val got = OutboundTls.roots(HttpPolicy.Trust.Bundle(List(HttpPolicy.Trust.Bundle.Paths("/nonexistent/ca.crt"))))
    assert(got.isLeft)

  test("live: archiv.ub.uni-heidelberg.de with the system's roots (HISTMERSION_LIVE_APIS=1, macOS)"):
    assume(
      sys.env.get("HISTMERSION_LIVE_APIS").contains("1") &&
        System.getProperty("os.name", "").toLowerCase.contains("mac"),
      "live, macOS only"
    )
    val cfg = AppConfig.load().acquire
    val plain =
      SttpHttp(cfg, tries = PolicyHttp.Tries(1), clock = () => java.time.Instant.now(java.time.Clock.systemUTC()))
        .bytes(Http.Url("https://archiv.ub.uni-heidelberg.de/"), Map.empty)
    assert(plain.isLeft, s"premise: with the JDK's roots alone the handshake fails, got $plain")
    val tls = OutboundTls.configure(cfg.tls.modify(_.systemTrust).setTo(TlsConfig.SystemTrust(true))).map(_._1)
    val fixed = SttpHttp(
      cfg,
      tries = PolicyHttp.Tries(1),
      tls = tls,
      clock = () => java.time.Instant.now(java.time.Clock.systemUTC())
    ).bytes(Http.Url("https://archiv.ub.uni-heidelberg.de/"), Map.empty)
    assert(fixed.isRight, s"with the system's roots: $fixed")
