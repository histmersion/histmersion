package com.histmersion
package util.http

import munit.FunSuite

final class AddressSuite extends FunSuite:
  private def v4(a: Int, b: Int, c: Int, d: Int): Address.Reach =
    Address.of(Vector(a.toByte, b.toByte, c.toByte, d.toByte)).reach

  private def v6(groups: Int*): Address.Reach =
    Address.of(groups.toVector.flatMap(group => Vector((group >> 8).toByte, group.toByte))).reach

  test("IPv4: loopback, private, link-local, CGNAT, multicast, reserved and documentation ranges are internal"):
    val internal = Seq(
      (0, 1, 2, 3),
      (10, 0, 0, 1),
      (100, 64, 0, 1),
      (100, 127, 255, 255),
      (127, 0, 0, 1),
      (169, 254, 169, 254),
      (172, 16, 0, 1),
      (172, 31, 255, 255),
      (192, 0, 0, 8),
      (192, 0, 2, 1),
      (192, 168, 1, 1),
      (198, 18, 0, 1),
      (198, 51, 100, 7),
      (203, 0, 113, 7),
      (224, 0, 0, 1),
      (240, 0, 0, 1),
      (255, 255, 255, 255)
    )
    internal.foreach((a, b, c, d) =>
      assertEquals(v4(a = a, b = b, c = c, d = d), Address.Reach.Internal, s"$a.$b.$c.$d")
    )
    Seq((8, 8, 8, 8), (93, 184, 216, 34), (100, 63, 0, 1), (100, 128, 0, 1), (172, 32, 0, 1), (192, 169, 0, 1))
      .foreach((a, b, c, d) => assertEquals(v4(a = a, b = b, c = c, d = d), Address.Reach.Public, s"$a.$b.$c.$d"))

  test("IPv6: unspecified, loopback, unique-local, link-local, multicast and documentation are internal"):
    assertEquals(v6(0, 0, 0, 0, 0, 0, 0, 0), Address.Reach.Internal)
    assertEquals(v6(0, 0, 0, 0, 0, 0, 0, 1), Address.Reach.Internal)
    assertEquals(v6(0xfd00, 0, 0, 0, 0, 0, 0, 1), Address.Reach.Internal)
    assertEquals(v6(0xfc12, 0, 0, 0, 0, 0, 0, 1), Address.Reach.Internal)
    assertEquals(v6(0xfe80, 0, 0, 0, 0, 0, 0, 1), Address.Reach.Internal)
    assertEquals(v6(0xff02, 0, 0, 0, 0, 0, 0, 1), Address.Reach.Internal)
    assertEquals(v6(0x2001, 0x0db8, 0, 0, 0, 0, 0, 1), Address.Reach.Internal)
    assertEquals(v6(0x2a00, 0x1450, 0x4001, 0x0800, 0, 0, 0, 0x200e), Address.Reach.Public)

  test("IPv6 carrying an IPv4 address (mapped, NAT64) is judged by that address"):
    assertEquals(v6(0, 0, 0, 0, 0, 0xffff, 0x7f00, 0x0001), Address.Reach.Internal)
    assertEquals(v6(0, 0, 0, 0, 0, 0xffff, 0x0808, 0x0808), Address.Reach.Public)
    assertEquals(v6(0x0064, 0xff9b, 0, 0, 0, 0, 0x0a00, 0x0001), Address.Reach.Internal)
    assertEquals(v6(0x0064, 0xff9b, 0, 0, 0, 0, 0x0808, 0x0808), Address.Reach.Public)

  test("IPv6's other internal forms: IPv4-compatible, site-local, Teredo, discard; 6to4 by its IPv4 address"):
    assertEquals(v6(0, 0, 0, 0, 0, 0, 0x7f00, 1), Address.Reach.Internal)
    assertEquals(v6(0, 0, 0, 0, 0, 0, 0x0808, 0x0808), Address.Reach.Internal)
    assertEquals(v6(0xfec0, 0, 0, 0, 0, 0, 0, 1), Address.Reach.Internal)
    assertEquals(v6(0x2001, 0, 0x4136, 0xe378, 0x8000, 0x63bf, 0x3fff, 0xfdd2), Address.Reach.Internal)
    assertEquals(v6(0x0100, 0, 0, 0, 0, 0, 0, 1), Address.Reach.Internal)
    assertEquals(v6(0x2002, 0xc0a8, 0x0101, 0, 0, 0, 0, 1), Address.Reach.Internal)
    assertEquals(v6(0x2002, 0x0808, 0x0808, 0, 0, 0, 0, 1), Address.Reach.Public)
    assertEquals(v6(0x2001, 0x4860, 0x4860, 0, 0, 0, 0, 0x8888), Address.Reach.Public)

  test("an address of any other length is internal"):
    assertEquals(Address.of(Vector[Byte](1, 2, 3)).reach, Address.Reach.Internal)

  test("a URL's transport is https or http, nothing else"):
    assertEquals(Url("https://example.org/").transport, Some(Url.Transport.Https))
    assertEquals(Url("HTTP://example.org/").transport, Some(Url.Transport.Http))
    assertEquals(Url("ftp://example.org/").transport, None)
    assertEquals(Url("no url").transport, None)

  test("an address owns its bytes and lends independent octets to the transport"):
    val source = Array[Byte](93, 1, 2, 3)
    val address = Address.of(source.toVector)
    source(0) = 127
    assertEquals(address.reach, Address.Reach.Public)
    val octets = address.octets
    assertEquals(octets.toVector, Vector[Byte](93, 1, 2, 3))
    octets(0) = 10
    assertEquals(address.reach, Address.Reach.Public)
    assertEquals(address.octets.toVector, Vector[Byte](93, 1, 2, 3))
