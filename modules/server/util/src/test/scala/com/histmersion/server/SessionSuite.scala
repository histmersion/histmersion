package com.histmersion
package server

import api.kernel.SessionToken
import domain.kernel.principal.Principal

import munit.FunSuite

import java.time.{Clock, Instant}
import java.time.ZoneOffset.UTC

final class SessionSuite extends FunSuite:
  private val lifetime = SessionKey.Lifetime(24L)

  private def keyAt(secret: String, at: Instant): SessionKey =
    new SessionKey(
      SessionKey.Material.of(secret),
      () => SessionKey.Material.of("a nonce"),
      Clock.fixed(at, UTC),
      lifetime
    )

  private val issuedAt = Instant.parse("2026-12-23T10:00:00Z")

  private val key = keyAt("a secret", issuedAt)

  test("an issued session opens as the local principal; one signed with another secret does not"):
    val issued = key.issued(SessionKey.Material.of("first"))
    assertEquals(key.open(issued.cookie), Some(Principal.Local))
    val other = keyAt("another secret", issuedAt)
    assertEquals(other.open(issued.cookie), None)
    assertEquals(key.open(SessionKey.Cookie.of("local.Zmlyc3Q.forged")), None)
    assertEquals(key.open(SessionKey.Cookie.of("person.Zmlyc3Q")), None)

  test("a session expires after its lifetime, and one issued in the future does not open"):
    val issued = key.issued(SessionKey.Material.of("first"))
    assertEquals(keyAt("a secret", issuedAt.plusSeconds(23L * 3600L)).open(issued.cookie), Some(Principal.Local))
    assertEquals(keyAt("a secret", issuedAt.plusSeconds(24L * 3600L)).open(issued.cookie), None)
    assertEquals(keyAt("a secret", issuedAt.minusSeconds(3600L)).open(issued.cookie), None)

  test("a session's token proves that session and no other"):
    val first = key.issued(SessionKey.Material.of("first"))
    val second = key.issued(SessionKey.Material.of("second"))
    assert(key.proves(first.cookie, first.token))
    assert(!key.proves(first.cookie, second.token))
    assert(SessionToken.read(SessionToken.written(first.token)).isDefined)

  test("the session cookie is HttpOnly, SameSite=Strict, ends with its lifetime, and is Secure only over https"):
    val issued = key.issued(SessionKey.Material.of("first"))
    val plain = ServerAuthentication.Opened(issued, secure = false).setCookie
    assertEquals(
      plain,
      s"histmersion-session=${SessionKey.Cookie.text(issued.cookie)}; Path=/; Max-Age=86400; HttpOnly; SameSite=Strict"
    )
    assert(ServerAuthentication.Opened(issued, secure = true).setCookie.endsWith("; SameSite=Strict; Secure"))
