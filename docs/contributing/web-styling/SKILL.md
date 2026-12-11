---
name: web-styling
description: Use when changing the Histmersion web UI's look — CSS, classes, colours, controls.
---

# Web styling

- **The look lives only in `style.css`.**
- **A UI state is a class,** never a Laminar style property.
- **A data value crosses as a CSS custom property.**
- **No colour literals in Scala:** every colour is a `:root` token, named through `Palette` or `ThemeTokens`.
- **One control look:**
  - buttons are `.btn` with its modifiers, and inputs are `.field`;
  - groups are `.btn-group`, and rows of groups are `.toolbar`;
  - sizes come from the control tokens.
- **A widget places controls; it never restyles them.**
- **Class names come from the generated `Class` names,** never literal text.
