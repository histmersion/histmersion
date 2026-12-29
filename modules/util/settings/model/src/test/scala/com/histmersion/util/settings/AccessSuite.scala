package com.histmersion
package util.settings

import kernel.Secret

import munit.FunSuite

final class AccessSuite extends FunSuite:
  private def network(text: Access.Written): Access.Network = text.network.getOrElse(fail(s"no network $text"))

  private def address(text: Access.Written): Access.Address = text.address.getOrElse(fail(s"no address $text"))

  private val here: Option[Access.Written] = Some(Access.Written("localhost:8000"))

  private val access = Access(
    trusted = Vector(network(Access.Written("127.0.0.0/8")), network(Access.Written("::1/128"))),
    authenticated = Vector(network(Access.Written("100.64.0.0/10"))),
    refused = Vector(network(Access.Written("127.0.0.66"))),
    proxies = Vector(network(Access.Written("127.0.0.0/8"))),
    hosts = Vector(Access.Written("archive.example")),
    origins = Vector(Access.Written("https://archive.example")),
    key = Some(Secret(Access.Written("sesame"))),
    delegate = Some(Secret(Access.Written("assistant")))
  )

  private def asked(
      remote: Access.Written,
      host: Option[Access.Written],
      origin: Option[Access.Written],
      bearer: Option[Access.Written],
      change: Access.Change,
      session: Access.Session = Access.Session.Absent
  ): Either[Access.Problem, Access.Admission] =
    access.admit(
      Access.Request(
        address(remote),
        forwarding = Forwarding.Absent,
        host = host,
        origin = origin,
        bearer = bearer,
        change = change,
        session = session
      )
    )

  private def forwarded(remote: Access.Written, forwarding: Forwarding): Either[Access.Problem, Access.Admission] =
    access.admit(
      Access.Request(
        address(remote),
        forwarding = forwarding,
        host = here,
        origin = None,
        bearer = None,
        change = Access.Change.Reads,
        session = Access.Session.Absent
      )
    )

  private def forwardedFor(chain: Forwarding.Header): Forwarding =
    Forwarding.Marked(forwarded = Vector.empty, forwardedFor = Vector(chain), realIp = Vector.empty)

  test("a request through a declared proxy is judged by the client address the proxy reports"):
    val proxy = Access.Written("127.0.0.1")
    assertEquals(forwarded(proxy, forwardedFor(Forwarding.Header("127.0.0.5"))), Right(Access.Admission.Anonymous))
    assertEquals(
      forwarded(proxy, forwardedFor(Forwarding.Header("100.101.102.103"))),
      Left(Access.Problem.KeyRequired)
    )
    assertEquals(forwarded(proxy, forwardedFor(Forwarding.Header("8.8.8.8"))), Left(Access.Problem.RefusedNetwork))

  test("the chain is walked from the right past the declared proxies"):
    assertEquals(
      forwarded(Access.Written("127.0.0.1"), forwardedFor(Forwarding.Header("100.101.102.103, 127.0.0.9"))),
      Left(Access.Problem.KeyRequired)
    )

  test("a request marked as forwarded from a peer no proxy network holds is refused"):
    assertEquals(
      forwarded(Access.Written("::1"), forwardedFor(Forwarding.Header("127.0.0.5"))),
      Left(Access.Problem.UndeclaredProxy)
    )

  test("a report that is hidden, malformed, too long or contradictory needs the key"):
    val proxy = Access.Written("127.0.0.1")
    assertEquals(forwarded(proxy, forwardedFor(Forwarding.Header("unknown"))), Left(Access.Problem.KeyRequired))
    assertEquals(forwarded(proxy, forwardedFor(Forwarding.Header("not an address"))), Left(Access.Problem.KeyRequired))
    assertEquals(
      forwarded(
        proxy,
        forwardedFor(
          Forwarding.Header(
            "1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,1.1.1.1,127.0.0.5"
          )
        )
      ),
      Left(Access.Problem.KeyRequired)
    )
    assertEquals(
      forwarded(
        proxy,
        Forwarding.Marked(
          forwarded = Vector(Forwarding.Header("for=127.0.0.5")),
          forwardedFor = Vector(Forwarding.Header("100.101.102.103")),
          realIp = Vector.empty
        )
      ),
      Left(Access.Problem.KeyRequired)
    )

  test("Forwarded's for= is read with quotes, brackets and ports"):
    assertEquals(
      Forwarding.Header.ofForwarded(Vector(Forwarding.Header("for=\"[::1]:4711\";proto=https, for=127.0.0.5:80"))),
      Some(
        Forwarding.Chain.of(
          Vector(
            Forwarding.Hop.Address(address(Access.Written("::1"))),
            Forwarding.Hop.Address(address(Access.Written("127.0.0.5")))
          )
        )
      )
    )
    assertEquals(Forwarding.Header.ofForwarded(Vector(Forwarding.Header("proto=https"))), None)
    assertEquals(
      Forwarding.Header.ofRealIp(Vector(Forwarding.Header("10.0.0.1"), Forwarding.Header("10.0.0.2"))),
      Some(Left(Forwarding.Fault.Malformed))
    )

  private def read(remote: Access.Written): Either[Access.Problem, Access.Admission] =
    asked(remote, host = here, origin = None, bearer = None, change = Access.Change.Reads)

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

  test("a trusted network is let in without a key as no one, never as the owner"):
    assertEquals(read(Access.Written("127.0.0.1")), Right(Access.Admission.Anonymous))
    assertEquals(read(Access.Written("::1")), Right(Access.Admission.Anonymous))

  test("the key is what makes a loopback request the key owner's"):
    val local = Access.Written("127.0.0.1")
    assertEquals(
      asked(local, host = here, origin = None, bearer = Some(Access.Written("sesame")), change = Access.Change.Writes),
      Right(Access.Admission.Keyed)
    )
    assertEquals(
      asked(local, host = here, origin = None, bearer = Some(Access.Written("open")), change = Access.Change.Reads),
      Left(Access.Problem.WrongKey)
    )

  test("the assistant's key admits as delegated, never as the owner; the owner's key wins"):
    val local = Access.Written("127.0.0.1")
    assertEquals(
      asked(
        local,
        host = here,
        origin = None,
        bearer = Some(Access.Written("assistant")),
        change = Access.Change.Writes
      ),
      Right(Access.Admission.Delegated)
    )
    assertEquals(
      asked(
        Access.Written("100.101.102.103"),
        host = here,
        origin = None,
        bearer = Some(Access.Written("assistant")),
        change = Access.Change.Reads
      ),
      Right(Access.Admission.Delegated)
    )

  test("a request that names no host is refused, whatever it carries"):
    assertEquals(
      asked(
        Access.Written("127.0.0.1"),
        host = None,
        origin = None,
        bearer = Some(Access.Written("sesame")),
        change = Access.Change.Reads
      ),
      Left(Access.Problem.MissingHost)
    )

  test("a server with no key admits no one as its owner"):
    val keyless = Access(
      trusted = access.trusted,
      authenticated = access.authenticated,
      refused = access.refused,
      proxies = access.proxies,
      hosts = access.hosts,
      origins = access.origins,
      key = None,
      delegate = None
    )
    assertEquals(
      keyless.admit(
        Access.Request(
          address(Access.Written("127.0.0.1")),
          forwarding = Forwarding.Absent,
          host = here,
          origin = None,
          bearer = Some(Access.Written("")),
          change = Access.Change.Reads,
          session = Access.Session.Absent
        )
      ),
      Left(Access.Problem.WrongKey)
    )

  test("a refused address is refused even inside a trusted network"):
    assertEquals(read(Access.Written("127.0.0.66")), Left(Access.Problem.RefusedNetwork))

  test("an authenticated network needs the key, and the key lets it in"):
    val tailnet = Access.Written("100.101.102.103")
    assertEquals(read(tailnet), Left(Access.Problem.KeyRequired))
    assertEquals(
      asked(tailnet, host = here, origin = None, bearer = Some(Access.Written("sesame")), change = Access.Change.Reads),
      Right(Access.Admission.Keyed)
    )
    assertEquals(
      asked(tailnet, host = here, origin = None, bearer = Some(Access.Written("open")), change = Access.Change.Reads),
      Left(Access.Problem.WrongKey)
    )

  test("an unlisted network is refused"):
    assertEquals(read(Access.Written("8.8.8.8")), Left(Access.Problem.RefusedNetwork))

  test("a Host header must name the loopback or a listed host"):
    assertEquals(hosted(Access.Written("localhost:8000")), Right(Access.Admission.Anonymous))
    assertEquals(hosted(Access.Written("[::1]:8000")), Right(Access.Admission.Anonymous))
    assertEquals(hosted(Access.Written("Archive.Example.")), Right(Access.Admission.Anonymous))
    assertEquals(hosted(Access.Written("rebound.example")), Left(Access.Problem.UnknownHost))

  test("a listed host is named with whatever port the request came to, as behind tailscale serve on :8443"):
    assertEquals(hosted(Access.Written("archive.example:8443")), Right(Access.Admission.Anonymous))
    assertEquals(hosted(Access.Written("ARCHIVE.example.:18844")), Right(Access.Admission.Anonymous))
    assertEquals(hosted(Access.Written("rebound.example:8443")), Left(Access.Problem.UnknownHost))
    assertEquals(hosted(Access.Written("archive.example.rebound.example:8443")), Left(Access.Problem.UnknownHost))

  test("a change from a foreign page is refused, a read from it is not"):
    val local = Access.Written("127.0.0.1")
    val evil = Some(Access.Written("https://evil.example"))
    assertEquals(
      asked(local, host = here, origin = evil, bearer = None, change = Access.Change.Reads),
      Right(Access.Admission.Anonymous)
    )
    assertEquals(
      asked(local, host = here, origin = evil, bearer = None, change = Access.Change.Writes),
      Left(Access.Problem.ForeignOrigin)
    )
    assertEquals(
      asked(
        local,
        host = here,
        origin = Some(Access.Written("http://localhost:8000")),
        bearer = None,
        change = Access.Change.Writes
      ),
      Right(Access.Admission.Anonymous)
    )

  private def sessioned(
      remote: Access.Written,
      change: Access.Change,
      session: Access.Session,
      bearer: Option[Access.Written] = None
  ): Either[Access.Problem, Access.Admission] =
    asked(remote, host = here, origin = None, bearer = bearer, change = change, session = session)

  test("a session lets a network that needs the key in, a refused network stays refused"):
    val tailnet = Access.Written("100.101.102.103")
    assertEquals(
      sessioned(tailnet, Access.Change.Reads, Access.Session.Unproven),
      Right(Access.Admission.Sessioned)
    )
    assertEquals(
      sessioned(tailnet, Access.Change.Writes, Access.Session.Proven),
      Right(Access.Admission.Sessioned)
    )
    assertEquals(
      sessioned(Access.Written("8.8.8.8"), Access.Change.Reads, Access.Session.Proven),
      Left(Access.Problem.RefusedNetwork)
    )

  test("a change carrying a session needs its token, even from a trusted network"):
    val local = Access.Written("127.0.0.1")
    assertEquals(
      sessioned(local, Access.Change.Writes, Access.Session.Unproven),
      Left(Access.Problem.ForgedRequest)
    )
    assertEquals(
      sessioned(local, Access.Change.Writes, Access.Session.Unproven, bearer = Some(Access.Written("sesame"))),
      Left(Access.Problem.ForgedRequest)
    )
    assertEquals(
      sessioned(local, Access.Change.Writes, Access.Session.Stale),
      Left(Access.Problem.StaleSession)
    )

  test("a stale session is no credential: a read falls back to the network's standing"):
    assertEquals(
      sessioned(Access.Written("127.0.0.1"), Access.Change.Reads, Access.Session.Stale),
      Right(Access.Admission.Anonymous)
    )
    assertEquals(
      sessioned(Access.Written("100.101.102.103"), Access.Change.Reads, Access.Session.Stale),
      Left(Access.Problem.KeyRequired)
    )

  test("a network is reached without a key: a listed network, a known host and a same-site change, nothing else"):
    def reached(
        remote: Access.Written,
        host: Option[Access.Written],
        origin: Option[Access.Written]
    ): Either[Access.Problem, Unit] =
      access.reached(
        Access.Request(
          address(remote),
          forwarding = Forwarding.Absent,
          host = host,
          origin = origin,
          bearer = Some(Access.Written("hmrt_not-the-key")),
          change = Access.Change.Writes,
          session = Access.Session.Absent
        )
      )
    val local = Access.Written("127.0.0.1")
    assertEquals(reached(local, host = here, origin = None), Right(()))
    assertEquals(
      reached(
        Access.Written("100.101.102.103"),
        host = Some(Access.Written("archive.example")),
        origin = Some(Access.Written("https://archive.example"))
      ),
      Right(())
    )
    assertEquals(
      reached(Access.Written("10.1.2.3"), host = here, origin = None),
      Left(Access.Problem.RefusedNetwork)
    )
    assertEquals(
      reached(Access.Written("127.0.0.66"), host = here, origin = None),
      Left(Access.Problem.RefusedNetwork)
    )
    assertEquals(
      reached(local, host = Some(Access.Written("elsewhere.example")), origin = None),
      Left(Access.Problem.UnknownHost)
    )
    assertEquals(
      reached(local, host = here, origin = Some(Access.Written("https://elsewhere.example"))),
      Left(Access.Problem.ForeignOrigin)
    )
