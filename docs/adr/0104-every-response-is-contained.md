# 0104. Every response is contained; uploaded figures are typed by their bytes

- Status: accepted
- Date: 2026-12-23

## Context

The security review (findings M1 and M6) found that figure uploads stored the Content-Type the client
chose, that SVG is an accepted image type, and that asset, picture and IIIF responses carried neither a
Content-Security-Policy nor `X-Content-Type-Options`; an HTML or scripted SVG "figure" opened from an
article ran in the server's origin and could take the page's session token. IIIF answered
`Access-Control-Allow-Origin: *`, so any website the user visited could read the library's images from
the loopback.

## Decision

- `Composition.contained`, an interceptor on every response, adds `X-Content-Type-Options: nosniff` and,
  where the endpoint set no policy of its own (the HTML pages set theirs), `Content-Security-Policy:
  default-src 'none'; frame-ancestors 'none'; sandbox`. A document served that way runs no script and
  loads nothing, whatever its type.
- An uploaded figure's MIME is read from its bytes (`Mime.sniffed`: PNG, JPEG, GIF, WebP, TIFF, SVG,
  else `application/octet-stream`); the client's `mime` is ignored. Converter and plugin renditions keep
  the type their producer declares and are contained by the policy above.
- IIIF answers no CORS header; the viewer is same-origin.

## Consequences

SVG stays a figure type (maps from Commons are SVG); opened directly it is shown inert.
