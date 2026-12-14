# Changelog

## 1.1 development

- Established a local Git baseline from the working 1.0 capture experiment. LIVE_CAPTURE.md records the original single-window investigation.
- Embedded the host macOS library in the client resources. A standalone JVM loaded the JAR and returned ABI 2.
- ABI 3 adds six independent capture slots, explicit discovery, frame caps, transparent RGBA and resize polling. Two native fixtures changed colors while one changed dimensions. Closing one left the other active.
