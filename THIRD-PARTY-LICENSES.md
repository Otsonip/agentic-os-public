# Third-party components

Only what is actually distributed is listed. Test-scope dependencies (JUnit, Cucumber) are not shipped
and are therefore absent.

## Runtime — Java

| Component | Version | Licence | Where |
|---|---|---|---|
Spring Boot (web, thymeleaf, security, actuator) | 3.5.16 | Apache-2.0 | `pom.xml` |
Jackson (databind, datatype-jdk8) | 2.x (Spring-managed) | Apache-2.0 | `core/`, `gateway/` |
Thymeleaf | 3.x (Spring-managed) | Apache-2.0 | `app/` |
LuaJ (`org.luaj:luaj-jse`) | 3.0.1 | MIT | `core/` |
`com.networknt:json-schema-validator` | 1.5.9 | Apache-2.0 | `core/` |

## Runtime — browser

| Component | Licence | Where |
|---|---|---|
htmx (`htmx.min.js`) | BSD 2-Clause | `app/src/main/resources/static/htmx.min.js` |

## Assets

| Component | Licence | Where |
|---|---|---|
Inter (SIL Open Font License 1.1) | OFL-1.1 | `brand/fonts/Inter.ttf` + `brand/fonts/OFL.txt` |

## Obligations in practice

- **Apache-2.0**: keep the licence text and any NOTICE files; do not imply endorsement; state changes if
  the source is modified. The full texts are available at apache.org/licenses/.
- **MIT (LuaJ)**: keep the copyright notice and permission text with the distribution.
- **BSD 2-Clause (htmx)**: keep the copyright notice; the minified file carries no header, so this file is
  the notice.
- **OFL-1.1 (Inter)**: may be bundled and embedded; may not be sold on its own; the licence text travels
  with it. The wordmark itself is outlines and is not a font distribution.

When a dependency is added, add a row here in the same commit. A distribution whose notices lag its
dependencies is a legal defect, not a documentation gap.
