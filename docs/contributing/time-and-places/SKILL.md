---
name: time-and-places
description: Use when handling years, periods, deep time, dated places or time-filtered views in Histmersion.
---

# Time and places (G86)

- **Years are historical:** signed, BCE negative, and there is no year 0. Arithmetic uses the explicit
  `Year.Astronomical`.
- **The earliest year is −10,000,000** (D5, owner 2026-12-11).
- **A time view shows only places whose period overlaps the window.**
  - Undated places appear only through evidence dated in the window.
  - A missing start is unknown, never "since forever".
- **Geometry:** a point is right only for sites. Regions and polities need shapes.
