# Contributing to Continuum

Thanks for helping improve Continuum.

## Development

- JDK 21+
- Run `./gradlew test` before opening a PR
- Prefer small, focused changes with tests for new behavior

## Documentation / i18n

User-facing docs live in:

| Edition | Path |
| --- | --- |
| English | `README.md` |
| 简体中文 | `docs/i18n/README.zh-CN.md` |
| 日本語 | `docs/i18n/README.ja.md` |
| Index | `docs/i18n/README.md` |

Update editions together when you change install steps, CLI flags, or score
targets. If you can only ship one language in a PR, file a follow-up tagged
`i18n`.

## Code style

Match existing Kotlin style in `src/main/kotlin/continuum`. Do not rebrand
domain terms like `harness/` tree paths unless you are deliberately migrating
on-disk formats.
