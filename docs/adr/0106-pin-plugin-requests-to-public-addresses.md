# 0106. Pin a plugin's requests to the public addresses its host names

- Status: proposed
- Date: 2026-12-23

## Context

The security review (finding L1, second half) found that `GrantedHttp` checks a request's host against
the plugin's grants by name only. A granted host whose DNS answers a loopback or private address (DNS
rebinding, or a hostile record) lets the plugin's requests reach services on the server's machine or
network. `HostDownload` already resolves once, refuses internal addresses and connects to the pinned
address; `GrantedHttp` does not. Some plugins legitimately reach internal addresses: `ai-local` talks to a
model server on `localhost`, and an operator may grant a LAN address explicitly.

## Decision (proposed)

- A grant names its host as a DNS name, an IP literal or `localhost`. Only a DNS-named grant is judged by
  its addresses: before each request and each redirect hop, `GrantedHttp` resolves the name once through
  `Http.addresses`, refuses it as `Unreachable` when any address is internal (`Address.reach`), and sends
  through the pinned public address (as `Http.download` does for bounded reads), with the Host header and
  TLS server name of the granted name.
- A grant that is an IP literal or `localhost` reaches exactly what it names, internal or not: granting it
  was the explicit decision. A redirect from a DNS-named grant to a literal or `localhost` is judged by the
  target's own grant, as every hop already is.
- The record and replay transports of the plugin testkit answer `addresses` with a public documentation
  address for every recorded host, so recorded suites keep passing; a test of the refusal answers a
  private one.

## Consequences

Each plugin request costs one resolution the JDK would have made anyway. The transport API needs a
pinned `send` beside the pinned `download`; that is the larger part of the change.
