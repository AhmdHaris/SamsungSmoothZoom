# Superseded document

This Camera-16.5-only policy was superseded by `docs/CAMERA_16_17_UNIVERSAL_CUBIC_TESTING.md` in source version `0.5.0-compat.3`.

The current policy is family-wide:

- every Samsung Camera `15.x` build is `CAMERA15_LOCKED`;
- every `16.x` build attempts Universal Cubic + Full Observer;
- every `17.x` build except `17.5.x` attempts Universal Cubic + Full Observer;
- `17.5.x` is generic-observer-only;
- `18.x` and newer unverified major families are generic-observer-only.

Do not use the old 16.5-specific matrix or `U16P5` run-ID examples as the current source contract. The current diagnostic run ID begins with `UC-`.
