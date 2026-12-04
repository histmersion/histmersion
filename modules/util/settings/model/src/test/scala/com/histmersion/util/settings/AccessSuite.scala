package com.histmersion.util.settings

import com.histmersion.kernel.Secret
import munit.FunSuite

final class AccessSuite extends FunSuite:
  private def network(text: Access.Written): Access.Network = text.network.getOrElse(fail(s"no network $text"))

  private def address(text: Access.Written): Access.Address = text.address.getOrElse(fail(s"no address $text"))

  private val access = Access(
    trusted = Vector(network(Access.Written("127.0.0.0/8")), network(Access.Written("::1/128"))),
    authenticated = Vector(network(Access.Written("100.64.0.0/10"))),
    refused = Vector(network(Access.Written("127.0.0.66"))),
    hosts = Vector(Access.Written("archive.example")),
    origins = Vector(Access.Written("https://archive.example")),
    key = Some(Secret(Access.Written("sesame")))
  )

  private def asked(
      remote: Access.Written,
      host: Option[Access.Written],
      origin: Option[Access.Written],
      bearer: Option[Access.Written],
      change: Access.Change
  ): Either[Access.Problem, Access.Admission] =
    access.admit(Access.Request(address(remote), host = host, origin = origin, bearer = bearer, change = change))

  private def read(remote: Access.Written): Either[Access.Problem, Access.Admission] =
    asked(remote, host = None, origin = None, bearer = None, change = Access.Change.Reads)

  private def hosted(host: Access.Written): Either[Access.Problem, Access.Admission] =
    asked(Access.Written("127.0.0.1"), host = Some(host), origin = None, bearer = None, change = Access.Change.Reads)

  test("addresses: IPv4, IPv6 with and without ::, IPv4 as its mapped IPv6"):
    assertEquals(address(Access.Written("::ffff:127.0.0.1")), address(Access.Written("127.0.0.1")))
    assertEquals(address(Access.Written("[::1]")), address(Access.Written("0:0:0:0:0:0:0:1")))
    assertEquals(Access.Written("1.2.3").address, None)
    assertEquals(Access.Written("256.0.0.1").address, None)
    assertEquals(Access.Written("1::2::3").address, None)
    assertEquals(Access.Written("12345::1").address, None)

  test("a network holds the addresses its prefix covers, IPv4 prefixes counted in the mapped space"):
    assert(network(Access.Written("127.0.0.0/8")).holds(address(Access.Written("127.255.0.9"))))
    assert(!network(Access.Written("127.0.0.0/8")).holds(address(Access.Written("128.0.0.1"))))
    assert(network(Access.Written("100.64.0.0/10")).holds(address(Access.Written("100.101.102.103"))))
    assert(!network(Access.Written("::1/128")).holds(address(Access.Written("127.0.0.1"))))
    assertEquals(Access.Written("10.0.0.0/33").network, None)

  test("a trusted network is let in without a key"):
    assertEquals(read(Access.Written("127.0.0.1")), Right(Access.Admission.Trusted))
    assertEquals(read(Access.Written("::1")), Right(Access.Admission.Trusted))

  test("a refused address is refused even inside a trusted network"):
    assertEquals(read(Access.Written("127.0.0.66")), Left(Access.Problem.RefusedNetwork))

  test("an authenticated network needs the key, and the key lets it in"):
    val tailnet = Access.Written("100.101.102.103")
    assertEquals(read(tailnet), Left(Access.Problem.KeyRequired))
    assertEquals(
      asked(tailnet, host = None, origin = None, bearer = Some(Access.Written("sesame")), change = Access.Change.Reads),
      Right(Access.Admission.Keyed)
    )
    assertEquals(
      asked(tailnet, host = None, origin = None, bearer = Some(Access.Written("open")), change = Access.Change.Reads),
      Left(Access.Problem.WrongKey)
    )

  test("an unlisted network is refused"):
    assertEquals(read(Access.Written("8.8.8.8")), Left(Access.Problem.RefusedNetwork))

  test("a Host header must name the loopback or a listed host"):
    assertEquals(hosted(Access.Written("localhost:8000")), Right(Access.Admission.Trusted))
    assertEquals(hosted(Access.Written("[::1]:8000")), Right(Access.Admission.Trusted))
    assertEquals(hosted(Access.Written("Archive.Example.")), Right(Access.Admission.Trusted))
    assertEquals(hosted(Access.Written("rebound.example")), Left(Access.Problem.UnknownHost))

  test("a change from a foreign page is refused, a read from it is not"):
    val local = Access.Written("127.0.0.1")
    val evil = Some(Access.Written("https://evil.example"))
    assertEquals(
      asked(local, host = None, origin = evil, bearer = None, change = Access.Change.Reads),
      Right(Access.Admission.Trusted)
    )
    assertEquals(
      asked(local, host = None, origin = evil, bearer = None, change = Access.Change.Writes),
      Left(Access.Problem.ForeignOrigin)
    )
    assertEquals(
      asked(
        local,
        host = None,
        origin = Some(Access.Written("http://localhost:8000")),
        bearer = None,
        change = Access.Change.Writes
      ),
      Right(Access.Admission.Trusted)
    )
