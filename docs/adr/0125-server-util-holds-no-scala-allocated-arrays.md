# 0125. The server's supporting part hands no Scala-allocated array to Java

- Status: accepted
- Date: 2026-12-31

## Context

The server is being split into parts by domain (`rewrite/design/server-modules.md`). Every new part is compiled with
`-language:experimental.separationChecking` from its first source; only the root `server` stays under the deferral
in `SeparationChecking.deferred`, until its own sources move. Under separation checking, an `Array[Byte]` that Scala
code allocates or keeps in a field carries a read capability, and a Java or unchecked library parameter
(`SecretKeySpec`, `Unpooled.wrappedBuffer`, tapir's byte-array body) accepts only an array with an empty capture set.
An array a Java method returns, passed straight on, is accepted.

Three of the sources moving into `server-util` held such arrays: `SessionKey.Material` kept its key and nonce bytes in
a field, `BodyCap.Refusal` kept the oversized answer's JSON as bytes, and `WebPage` read an asset into a byte array
inside `try … finally stream.close()` and returned it out of that scope.

## Decision

- `SessionKey.Material` keeps its bytes as their URL-safe Base64 text. The HMAC key is a `SecretKeySpec` built from
  `Base64.Decoder.decode` of that text when a token is signed. Fresh material comes from a `KeyGenerator` for
  `HmacSHA256` initialised with the server's `SecureRandom` (256 bits, as the 32 drawn bytes before), and is written
  as the Base64 of `SecretKey.getEncoded`. `Material.of(text)` encodes the text's UTF-8 bytes, so a cookie signed
  with a given secret is unchanged.
- `BodyCap.Refusal` carries the answer as JSON text, and the handler writes it with `Unpooled.copiedBuffer(text,
  UTF_8)`, taking the length from the buffer.
- `WebPage` serves a bundled asset as an input-stream body (`inputStreamBody`, or `jsonStream` for JSON), which the
  tapir server reads and closes, instead of reading it into bytes first. The answer is sent chunked, without a
  `Content-Length`.

## Consequences

- `server-util` compiles with separation checking and no deferral key.
- New code in the server parts follows the same rule: bytes cross into Java as a Java-returned array, a stream, a
  `ByteBuffer` the method owns, or text.
