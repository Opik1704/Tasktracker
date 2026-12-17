# Этап 3 — Управление участниками команды

## 0. Место этапа в плане проекта

Нумерация этапов в `docs/specs` и нумерация пунктов в `ROADMAP.md` **не совпадают**:

| Файл этапа | Содержание | Пункт ROADMAP |
|---|---|---|
| `stage-1.md` | Команда: сущность, создание, просмотр | ROADMAP 1 |
| `stage-2.md` | Статистика на главной странице | — (нет в ROADMAP) |
| **`stage-3.md`** | **Управление участниками команды** | **ROADMAP 2** |

Основание для выделения этого этапа: в коде уже есть `Team`, `TeamRepository`,
`TeamService`, `TeamController`, но реализованы только **создание и просмотр**
команды. Управление участниками отсутствует, при этом `Team.members` и
`Team.removeMember(...)` уже существуют и покрыты тестами репозитория.
Подтверждено тестами: `TeamServiceTest` (5 тестов) и `TeamControllerTest`
(13 тестов) не содержат ни одного сценария добавления или удаления участника.

---

## 1. Цель

Дать владельцу команды возможность добавлять и удалять участников,
не затрагивая остальные части системы.

Этап **не** включает:

- командные задачи и поле `teamId` в `Task` (ROADMAP 3);
- выход из команды и удаление команды (ROADMAP 4);
- уведомления о командных задачах и прочие события ROADMAP 5;
- приглашения по токену, роли внутри команды, лимиты участников.

---

## 2. Область изменений

### 2.1. Существующие классы, которые используются без изменений

| Класс | Что используется |
|---|---|
| `models/Team.java` | `getId()`, `getName()`, `getOwnerId()`, `getMembers()`, `addMember(User)`, `removeMember(User)`, `isMember(Long)` |
| `repo/TeamRepository.java` | `findWithMembersById(Long)`, `findByIdAndOwnerId(Long, Long)` |
| `repo/UserRepository.java` | `findByEmail(String)` |
| `security/CustomUserDetails.java` | `getId()`, `getUsername()` |
| `exception/team/TeamAccessDeniedException.java` | 403, уже есть в `GlobalExceptionHandler` |
| `exception/team/TeamNotFoundException.java` | 404, уже есть в `GlobalExceptionHandler` |
| `exception/base/BusinessRuleViolationException.java` | 302 + flash `errorMessage` |
| `service/NotificationService.java` | `send(User, String)` |
| `service/AuditLogService.java` | `record(...)`, `ENTITY_TEAM` |
| `dto/TeamCreateDto.java` | образец стиля DTO с валидацией |

### 2.2. Новые классы

| Файл | Назначение |
|---|---|
| `dto/TeamMemberDto.java` | DTO формы добавления участника |
| `test/service/TeamServiceMemberTest.java` | тесты сервиса (создаются первыми) |
| `test/controllers/TeamMemberControllerTest.java` | тесты контроллера (создаются первыми) |

### 2.3. Изменяемые классы

| Файл | Что меняется |
|---|---|
| `service/TeamService.java` | `addMember(Long teamId, String email, CustomUserDetails actor)`, `removeMember(Long teamId, Long userId, CustomUserDetails actor)` |
| `controllers/TeamController.java` | два новых обработчика POST |
| `service/AuditLogService.java` | две новые константы действий |
| `resources/templates/team-details.html` | форма добавления, кнопки удаления, flash-сообщения |

### 2.4. Что меняться не должно

- `models/Team.java`, `models/User.java` — структура сущностей и связей;
- `repo/TeamRepository.java`, `repo/UserRepository.java` — новых запросов не требуется;
- `WebSecurityConfig` — `/teams/**` уже требует аутентификации (`anyRequest().authenticated()`), CSRF включён;
- схема БД — **миграция не нужна**, таблицы `teams` и `team_members` созданы в `V3`;
- `NotificationService`, `AuditLogService` — используются как есть, без рефакторинга;
- `stage-1.md`, `stage-2.md` и их тесты.

---

## 3. API

### 3.1. `POST /teams/{id}/members`

Добавление участника владельцем команды.

Параметры формы (`TeamMemberDto`):

| Поле | Тип | Ограничения |
|---|---|---|
| `email` | String | `@NotBlank` «Email участника обязателен», `@Email` «Некорректный формат email» |

Поведение:

| Ситуация | Результат |
|---|---|
| Успех | `302` → `/teams/{id}`, flash `successMessage` |
| Участник уже в команде | `302` → `/teams/{id}`, flash `errorMessage` (идемпотентно, БД не меняется) |
| Пользователь с таким email не найден | `302` → `/teams/{id}`, flash `errorMessage` |
| Ошибка валидации email | `302` → `/teams/{id}`, flash `errorMessage` |
| Команда не найдена | `404` |
| Пользователь не владелец | `403` |
| Пользователь не участник | `403` |
| Не аутентифицирован | `302` → `/authorization` |

### 3.2. `POST /teams/{id}/members/{userId}/remove`

Удаление участника владельцем команды.

| Ситуация | Результат |
|---|---|
| Успех | `302` → `/teams/{id}`, flash `successMessage` |
| Владелец пытается удалить себя | `302` → `/teams/{id}`, flash `errorMessage` |
| Удаляемый пользователь не участник | `302` → `/teams/{id}`, flash `errorMessage` |
| Команда не найдена | `404` |
| Пользователь не владелец | `403` |
| Пользователь не участник | `403` |
| Не аутентифицирован | `302` → `/authorization` |

Почему POST, а не DELETE: в проекте **не подключён** `HiddenHttpMethodFilter`
(проверено: нет ни зависимости, ни конфигурации), поэтому `method="post"` +
`_method=delete` не работает. Все действия в проекте выполняются через POST
(например, `POST /all-tasks/delete/{id}`).

---

## 4. Бизнес-правила

| ID | Правило |
|---|---|
| BR-1 | Добавлять и удалять участников может **только владелец** команды (`team.ownerId == currentUser.getId()`). |
| BR-2 | Владелец始终 является участником и **не может быть удалён** из своей команды. |
| BR-3 | Один и тот же пользователь **не может быть добавлен дважды**; повторное добавление не создаёт дубль и не меняет данные. |
| BR-4 | Нельзя добавить пользователя, которого нет в системе, включая soft-deleted (`@SQLRestriction` скрывает его, `findByEmail` вернёт пусто). |
| BR-5 | Нельзя удалить пользователя, который не является участником команды. |
| BR-6 | После удаления участника команда остаётся существовать; её состав уменьшается на одного участника. Владелец остаётся. |
| BR-7 | Удаление участника **не** удаляет и **не** изменяет его задачи, уведомления и записи аудита. |
| BR-8 | Каждое успешное добавление и удаление записывается в аудит (действие, команда, инициатор). |
| BR-9 | Добавленный пользователь получает уведомление (см. ADR-3). |

---

## 5. Ограничения доступа

| Роль | Действие | Ответ |
|---|---|---|
| Владелец | добавить / удалить | разрешено |
| Участник (не владелец) | добавить / удалить | `403` `TeamAccessDeniedException` |
| Не участник | добавить / удалить | `403` `TeamAccessDeniedException` |
| Не аутентифицирован | добавить / удалить | `302` → `/authorization` |
| Администратор | добавить / удалить | **не разрешено** (см. ADR-5) |

Проверка владельца выполняется в сервисе через
`teamRepository.findByIdAndOwnerId(teamId, actorId)` — этот метод уже существует
и покрыт тестами (`TeamRepositoryTest.findByIdAndOwnerId_...`).

Проверка доступа к команде для не-участника в контроллере не дублируется:
если команда найдена, но пользователь не владелец и не участник, сервис бросает
`TeamAccessDeniedException`.

---

## 6. Обработка ошибок

| Исключение | Обработчик | Ответ |
|---|---|---|
| `TeamNotFoundException` | `GlobalExceptionHandler` | `404` |
| `TeamAccessDeniedException` | `GlobalExceptionHandler` | `403` |
| `BusinessRuleViolationException` | `GlobalExceptionHandler` | `302` → Referer + flash `errorMessage` |
| `MethodArgumentNotValidException` | `GlobalExceptionHandler` | `302` → Referer + flash `errorMessage` |

`BusinessRuleViolationException` используется для BR-3, BR-5 и BR-2
(нарушение бизнес-правила), чтобы сообщение попадало пользователю во flash,
а не терялось в 500. Это соответствует существующему поведению проекта:
`TeamService`/`RegistrationService` уже бросают это исключение при нарушении правил.

---

## 7. Классы и методы

### 7.1. `dto/TeamMemberDto.java`

```java
public class TeamMemberDto {
    @NotBlank(message = "Email участника обязателен")
    @Email(message = "Некорректный формат email")
    private String email;
    // геттер, сеттер, конструктор без аргументов
}
```

Стиль — как у `TeamCreateDto`: ручные геттеры/сеттеры, без Lombok.

### 7.2. `TeamService`

```java
public User addMember(Long teamId, String email, CustomUserDetails actor)
public void removeMember(Long teamId, Long memberUserId, CustomUserDetails actor)
```

Реализация `addMember`:

1. Найти команду через `findByIdAndOwnerId(teamId, actor.getId())`,
   иначе `TeamNotFoundException`.
2. Найти пользователя через `userRepository.findByEmail(email)`.
   Если пусто — `BusinessRuleViolationException("Пользователь с email ... не найден")`.
3. Если `team.isMember(user.getId())` — `BusinessRuleViolationException("Пользователь уже состоит в команде")`.
4. `team.addMember(user)`; `teamRepository.save(team)`.
5. `notificationService.send(user, "Вас добавили в команду ...")`.
6. `auditLogService.record(actor.getId(), actor.getUsername(), ACTION_TEAM_MEMBER_ADDED, ENTITY_TEAM, teamId, ...)`.
7. Вернуть `user`.

Реализация `removeMember`:

1. Найти команду через `findByIdAndOwnerId(teamId, actor.getId())`,
   иначе `TeamNotFoundException`.
2. Если `memberUserId.equals(team.getOwnerId())` — `BusinessRuleViolationException("Владельца нельзя удалить из команды")`.
3. Найти участника в `team.getMembers()` по `id`; если нет —
   `BusinessRuleViolationException("Пользователь не состоит в команде")`.
4. `team.removeMember(user)`; `teamRepository.save(team)`.
5. `auditLogService.record(...)` с `ACTION_TEAM_MEMBER_REMOVED`.
6. Вернуть `void`.

Оба метода помечаются `@Transactional` (наследуется от класса).

### 7.3. `AuditLogService`

Добавить две константы рядом с существующими:

```java
public static final String ACTION_TEAM_MEMBER_ADDED = "TEAM_MEMBER_ADDED";
public static final String ACTION_TEAM_MEMBER_REMOVED = "TEAM_MEMBER_REMOVED";
```

Существующие константы и методы не меняются.

### 7.4. `TeamController`

```java
@PostMapping("/{id}/members")
public String addMember(@PathVariable Long id,
                        @Valid @ModelAttribute("memberForm") TeamMemberDto memberForm,
                        BindingResult bindingResult,
                        @AuthenticationPrincipal CustomUserDetails currentUser)

@PostMapping("/{id}/members/{userId}/remove")
public String removeMember(@PathVariable Long id,
                           @PathVariable Long userId,
                           @AuthenticationPrincipal CustomUserDetails currentUser)
```

Контроллер только валидирует вход и делегирует в `TeamService`;
бизнес-логика в контроллере не дублируется.

### 7.5. `templates/team-details.html`

- список участников: ФИО + email + кнопка «Удалить» (видна только владельцу);
- форма добавления участника (поле email + кнопка «Добавить»), только владельцу;
- блок сообщений из `successMessage` / `errorMessage`;
- ссылки на `/teams` и `/teams/new` сохраняются.

Признак владельца в шаблоне: `team.ownerId == currentUserId` либо
`#authorization.expression('hasRole(...)')` не подходит (роль тут не при чём),
поэтому контроллер кладёт в модель булево `isOwner`.

---

## 8. Критерии приёмки

| AC | Критерий |
|---|---|
| **AC-1** | Владелец может добавить участника по email: участник появляется в `team.members`, операция отражается в аудите. |
| **AC-2** | Владелец может удалить участника: участник исчезает из `team.members`, остальные участники и владелец остаются. |
| **AC-3** | Не-владелец (даже участник команды) получает `403` при попытке добавить или удалить участника. |
| **AC-4** | Не-участник команды получает `403` при попытке добавить или удалить участника. |
| **AC-5** | Команда не найдена → `404` для обеих операций. |
| **AC-6** | Попытка добавить существующего участника не создаёт дубль в `team_members`. |
| **AC-7** | Попытка добавить несуществующий email не создаёт участника и возвращает сообщение об ошибке. |
| **AC-8** | Владелец не может быть удалён из команды. |
| **AC-9** | Удаление несуществующего участника возвращает сообщение об ошибке и не меняет состав. |
| **AC-10** | Не аутентифицированный запрос перенаправляется на `/authorization`. |
| **AC-11** | Успешные операции выполняются по шаблону PRG: `302` на `/teams/{id}` с flash-сообщением. |
| **AC-12** | Каждое успешное добавление и удаление создаёт запись в `audit_logs` с типом `TEAM_MEMBER_ADDED` / `TEAM_MEMBER_REMOVED`. |
| **AC-13** | Добавленный пользователь получает уведомление (см. ADR-3). |
| **AC-14** | Валидация email: пустое значение и некорректный формат не создают участника. |
| **AC-15** | Все существующие тесты `TeamServiceTest`, `TeamControllerTest`, `TeamRepositoryTest` продолжают проходить без изменений. |

---

## 9. Тестовые сценарии

### 9.1. `TeamServiceMemberTest` (новый, сервисный уровень)

| # | Тест | Что проверяет |
|---|---|---|
| 1 | `addMember_byEmail_addsMemberToTeam` | участник добавлен, `team.isMember(userId)` истинно (AC-1) |
| 2 | `addMember_duplicateUser_throwsBusinessRule` | повторное добавление бросает `BusinessRuleViolationException`, состав не изменился (AC-6) |
| 3 | `addMember_unknownEmail_throwsBusinessRule` | неизвестный email → `BusinessRuleViolationException` (AC-7) |
| 4 | `addMember_asNonOwner_throwsTeamAccessDenied` | не-владелец → `TeamAccessDeniedException` (AC-3) |
| 5 | `addMember_nonexistentTeam_throwsTeamNotFound` | `TeamNotFoundException` (AC-5) |
| 6 | `removeMember_byOwner_removesMember` | участник удалён, владелец остался (AC-2) |
| 7 | `removeMember_ownerSelf_throwsBusinessRule` | удаление владельца → `BusinessRuleViolationException` (AC-8) |
| 8 | `removeMember_notAMember_throwsBusinessRule` | удаление не-участника → `BusinessRuleViolationException` (AC-9) |
| 9 | `removeMember_asNonOwner_throwsTeamAccessDenied` | не-владелец → `TeamAccessDeniedException` (AC-3) |
| 10 | `addMember_sendsNotificationToNewMember` | пользователю создано уведомление (AC-13) |
| 11 | `addMember_writesAuditLog` | в `audit_logs` есть запись `TEAM_MEMBER_ADDED` (AC-12) |
| 12 | `removeMember_writesAuditLog` | в `audit_logs` есть запись `TEAM_MEMBER_REMOVED` (AC-12) |

### 9.2. `TeamMemberControllerTest` (новый, MockMvc)

| # | Тест | Ожидание |
|---|---|---|
| 1 | `addMember_asOwner_redirectsToTeam` | `302` → `/teams/{id}` (AC-11) |
| 2 | `addMember_asNonOwner_returns403` | `403` (AC-3) |
| 3 | `addMember_asNonMember_returns403` | `403` (AC-4) |
| 4 | `addMember_nonexistentTeam_returns404` | `404` (AC-5) |
| 5 | `addMember_blankEmail_redirectsWithError` | `302` → `/teams/{id}` + `errorMessage` (AC-14) |
| 6 | `addMember_invalidEmail_redirectsWithError` | `302` → `/teams/{id}` + `errorMessage` (AC-14) |
| 7 | `addMember_duplicate_redirectsWithError` | `302` → `/teams/{id}` + `errorMessage` (AC-6) |
| 8 | `removeMember_asOwner_redirectsToTeam` | `302` → `/teams/{id}` (AC-11) |
| 9 | `removeMember_ownerSelf_redirectsWithError` | `302` → `/teams/{id}` + `errorMessage` (AC-8) |
| 10 | `removeMember_asNonOwner_returns403` | `403` (AC-3) |
| 11 | `removeMember_notAMember_redirectsWithError` | `302` + `errorMessage` (AC-9) |
| 12 | `addMember_unauthenticated_redirectsToAuthorization` | `302` → `/authorization` (AC-10) |
| 13 | `teamDetails_asOwner_showsAddForm` | в модели есть `isOwner = true` (AC-1, UI) |

### 9.3. Что не меняется

`TeamServiceTest`, `TeamControllerTest`, `TeamRepositoryTest`, а также все тесты
других этапов. Изменение существующих тестов на этапе реализации запрещено.

### 9.4. Граничные случаи, которые нужно проверить отдельно

- email с пробелами по краям (`" user@test.com "`) — `findByEmail` не найдёт;
  решение: `email.trim()` перед поиском;
- email в верхнем регистре — поиск чувствителен к регистру;
  решение зафиксировано в ADR-2;
- добавление soft-deleted пользователя — `findByEmail` вернёт пусто, сработает BR-4;
- удаление участника, у которого есть задачи — задачи не затрагиваются (BR-7);
- одновременное изменение состава двумя запросами — `@Version` у `Team`
  даёт `ObjectOptimisticLockingFailureException`, который уже обработан в
  `GlobalExceptionHandler` (redirect + flash).

---

## 10. Последовательность реализации (TDD)

Согласно `AGENTS.md`: сначала тесты, затем код; на этапе кода тесты не менять.

| Шаг | Действие |
|---|---|
| 1 | Создать `TeamServiceMemberTest` — упасть на компиляции/нехватке методов. |
| 2 | Добавить `TeamMemberDto`, методы `addMember`/`removeMember` в `TeamService`. |
| 3 | Добавить константы в `AuditLogService`, инъекцию `NotificationService` в `TeamService`. |
| 4 | Прогнать `TeamServiceMemberTest` — должно быть зелено. |
| 5 | Создать `TeamMemberControllerTest` — упасть на отсутствии эндпоинтов. |
| 6 | Добавить обработчики в `TeamController`, обновить `team-details.html`. |
| 7 | Прогнать `TeamMemberControllerTest` — должно быть зелено. |
| 8 | Полный прогон `./mvnw test` — все тесты зелёные, регрессий нет. |

Команда тестов: `./mvnw test`.
Если после 5 попыток подряд тесты не проходят — остановиться и описать проблему.

---

## 11. Архитектурные решения, требующие согласования

| ADR | Вопрос | Рекомендация | Альтернатива |
|---|---|---|---|
| **ADR-1** | Как идентифицировать добавляемого пользователя: по email или по числовому ID? | **По email** — пользователь не знает внутренних ID; `UserRepository.findByEmail` уже есть. | По ID: проще для тестов, но неудобно в UI. |
| **ADR-2** | Нормализация email: приводить ли к нижнему регистру и обрезать пробелы? | **Обрезать пробелы (`trim`) и приводить к нижнему регистру** перед поиском, чтобы `User@Example.com` и `user@example.com` не расходились. | Не нормализовать — тогда добавление зависит от регистра, что путает пользователей. |
| **ADR-3** | Отправлять ли уведомление добавляемому пользователю в рамках этого этапа? | **Да**, через существующий `NotificationService.send(User, String)`. Это не требует новой инфраструктуры и логично завершает действие «добавили в команду». | Перенести в ROADMAP 5 — тогда AC-10 и AC-13 нужно убрать из этого этапа. |
| **ADR-4** | Что делать при добавлении уже состоящего в команде пользователя: ошибка или идемпотентный no-op? | **Ошибка с flash-сообщением** (`BusinessRuleViolationException`) — пользователь понимает, что действие не выполнено. | Идемпотентный no-op с success-сообщением — меньше ошибок в UI, но скрывает причину. |
| **ADR-5** | Распространяется ли право управления участниками на роль `ADMIN`? | **Нет, только владелец** — прямо соответствует требованию задачи. | Разрешить `ADMIN` — удобнее для поддержки, но расширяет модель прав. |
| **ADR-6** | Как отвечать на ошибки валидации email: `200` с формой или `302` с flash? | **`302` с flash `errorMessage`** (PRG) — операция живёт на странице деталей команды, отдельной формы нет. | `200` с формой, как в `createTeam` — потребует пересобирать всю страницу деталей. |
| **ADR-7** | Нужна ли отдельная страница `GET /teams/{id}/members` или достаточно блока на `team-details.html`? | **Достаточно блока на `team-details.html`** — меньше кода, состав команды небольшой. | Отдельная страница — пригодится, если состав станет большим и понадобится пагинация. |
| **ADR-8** | Ограничивать ли максимальное число участников? | **Нет** — искусственное ограничение без требования. | Лимит (например, 50) — защита от злоупотреблений, но не обоснован задачей. |
| **ADR-9** | Нужна ли новая миграция БД? | **Нет** — `teams` и `team_members` уже созданы в `V3`; новых полей и таблиц не требуется. | — |

---

## 12. Риски

| Риск | Оценка | Мера |
|---|---|---|
| Дублирование проверки владельца в контроллере и сервисе | Средняя | Проверка только в сервисе (`findByIdAndOwnerId`); контроллер лишь валидирует форму. |
| `User.equals`/`hashCode` по `id` и удаление из `Set` | Низкая | `Team.removeMember` уже реализован и покрыт тестами репозитория; новых тестов достаточно. |
| EAGER-загрузка `members` через `@EntityGraph` при каждом запросе | Низкая | Не worsen: `findWithMembersById` уже используется в `getTeamById`; отдельная оптимизация вне этапа. |
| NPE при `currentUser == null` в `teamDetails` | Низкая, вне этапа | Закрыто `anyRequest().authenticated()`; отдельная задача. |
| Flash-сообщения не отображаются в шаблоне | Средняя | В `team-details.html` добавить блоки `successMessage`/`errorMessage` (проверяется тестом AC-11). |
| Изменение тестов на этапе реализации | Запрещено | Тесты пишутся первыми и далее не правятся. |

---

## 13. Ожидаемый результат

- Владелец добавляет и удаляет участников на странице команды.
- Не-владелец и не-участник получают `403`; несуществующая команда — `404`.
- Действия фиксируются в аудите; добавленный пользователь получает уведомление.
- Схема БД не меняется, новых зависимостей нет.
- Все существующие тесты проходят; добавлено 12 тестов сервиса и 13 тестов контроллера.