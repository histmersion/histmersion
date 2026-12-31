package com.histmersion
package server

import api.kernel.SessionToken
import domain.kernel.principal.Principal
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

import java.nio.charset.StandardCharsets.UTF_8
import java.security.{MessageDigest, SecureRandom}
import java.time.{Clock, Duration, Instant}
import java.util.Base64
import javax.crypto.{KeyGenerator, Mac}
import javax.crypto.spec.SecretKeySpec

final class SessionKey(
    secret: SessionKey.Material,
    nonces: SessionKey.Nonces,
    clock: Clock,
    lifetime: SessionKey.Lifetime
):
  def issue(): SessionKey.Issued = issued(nonces.next())

  def issued(nonce: SessionKey.Material): SessionKey.Issued =
    val payload = s"${SessionKey.local}.${clock.instant().getEpochSecond.toString}.${nonce.written}"
    val cookie = SessionKey.Cookie.of(s"$payload.${signed(s"session:$payload")}")
    SessionKey.Issued(cookie, token(cookie), lifetime)

  def resumed(cookie: SessionKey.Cookie): Option[SessionKey.Issued] =
    open(cookie).map(_ => SessionKey.Issued(cookie, token(cookie), lifetime))

  def open(cookie: SessionKey.Cookie): Option[Principal] =
    SessionKey.Cookie.text(cookie).split('.').toVector match
      case Vector(principal, issued, nonce, signature)
          if principal == SessionKey.local &&
            same(offered = signature, expected = signed(s"session:$principal.$issued.$nonce")) &&
            issued.toLongOption.exists(current) =>
        Some(Principal.Local)
      case _ => None

  def proves(cookie: SessionKey.Cookie, offered: SessionToken): Boolean =
    same(offered = SessionToken.written(offered), expected = SessionToken.written(token(cookie)))

  private def current(issuedSecond: Long): Boolean =
    val now = clock.instant()
    val issued = Instant.ofEpochSecond(issuedSecond)
    !issued.isAfter(now.plus(SessionKey.skew)) && issued.plus(lifetime.duration).isAfter(now)

  private def token(cookie: SessionKey.Cookie): SessionToken =
    SessionToken.of(signed(s"token:${SessionKey.Cookie.text(cookie)}"))

  private def signed(text: String): String =
    val mac = Mac.getInstance(SessionKey.algorithm)
    mac.init(secret.key)
    SessionKey.encoder.encodeToString(mac.doFinal(text.getBytes(UTF_8)))

  private def same(offered: String, expected: String): Boolean =
    MessageDigest.isEqual(offered.getBytes(UTF_8), expected.getBytes(UTF_8))

object SessionKey:
  private def algorithm: String = "HmacSHA256"
  private def local: String = "local"
  private def encoder: Base64.Encoder = Base64.getUrlEncoder.withoutPadding
  private def decoder: Base64.Decoder = Base64.getUrlDecoder
  private def skew: Duration = Duration.ofMinutes(5)

  def cookieName: String = "histmersion-session"

  def random(source: SecureRandom, clock: Clock, lifetime: Lifetime): SessionKey =
    SessionKey(Material.drawn(source), () => Material.drawn(source), clock, lifetime)

  final class Material private (private[SessionKey] val written: String):
    private[SessionKey] def key: SecretKeySpec = SecretKeySpec(decoder.decode(written), algorithm)

  object Material:
    private def bits: Int = 256

    def drawn(source: SecureRandom): Material =
      val generator = KeyGenerator.getInstance(algorithm)
      generator.init(bits, source)
      Material(encoder.encodeToString(generator.generateKey().getEncoded))

    def of(text: String): Material = Material(encoder.encodeToString(text.getBytes(UTF_8)))

  trait Nonces:
    def next(): Material

  type Lifetime = Lifetime.T
  object Lifetime extends Newtype[Long, Positive]:
    extension (lifetime: Lifetime)
      def duration: Duration = Duration.ofHours(unwrap(lifetime))
      def seconds: Long = duration.getSeconds

  type Cookie = Cookie.T

  object Cookie extends Newtype[String, Pure]:
    def of(text: String): Cookie = carry(text)
    def text(cookie: Cookie): String = unwrap(cookie)

  final case class Issued(cookie: Cookie, token: SessionToken, lifetime: Lifetime)
