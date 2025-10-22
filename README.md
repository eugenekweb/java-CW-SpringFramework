# Hotel Booking Microservices System

Распределенная система бронирования отелей на базе Spring Boot 3.5.6 с микросервисной архитектурой.

## Архитектура

Система состоит из 5 модулей:

- **shared** - Общие DTO, exceptions, IdempotencyRecord, API константы
- **eureka-server** (порт 8761) - Service Registry для динамического обнаружения сервисов
- **gateway** (порт 8080) - API Gateway с JWT аутентификацией и трассировкой запросов
- **hotel-service** (порт 8082) - Управление отелями и номерами
- **booking-service** (порт 8083) - Управление бронированиями и пользователями

### Архитектурная диаграмма

```mermaid
graph TB
    Client[Клиент/Postman]

    subgraph Gateway Layer
        GW[API Gateway :8080]
        CF1[CorrelationIdFilter]
        CF2[JwtAuthenticationFilter]
        CF3[InternalTokenFilter]
    end

    subgraph Service Discovery
        Eureka[Eureka Server :8761]
    end

    subgraph Booking Service :8083
        BS[BookingController]
        UC[UserController]
        BSS[BookingSagaService]
        HSC[HotelServiceClient]
        SCS[SagaCompensationService]
        BDB[(H2 Database<br/>bookings<br/>users<br/>idempotency_records)]
    end

    subgraph Hotel Service :8082
        HC[HotelController]
        RC[RoomController]
        RS[RoomService]
        HDB[(H2 Database<br/>hotels<br/>rooms<br/>room_slots<br/>idempotency_records)]
    end

    Client -->|HTTP Requests| GW
    GW --> CF1 --> CF2 --> CF3

    CF3 -->|/v1/api/booking/**<br/>/v1/api/user/**| BS
    CF3 -->|/v1/api/hotels/**<br/>/v1/api/rooms/**| HC

    GW -.->|Service Discovery| Eureka
    BS -.->|Register| Eureka
    HC -.->|Register| Eureka

    BS --> BSS
    BSS --> HSC
    BSS --> SCS
    HSC -->|Internal API<br/>X-Internal-Token| RC
    SCS -->|Compensation| RC

    BSS --> BDB
    UC --> BDB
    RS --> HDB
    RC --> RS

    style GW fill:#e1f5ff
    style Eureka fill:#fff4e1
    style BS fill:#e8f5e9
    style HC fill:#e8f5e9
    style BDB fill:#f3e5f5
    style HDB fill:#f3e5f5
```

## Технологический стек

- **Java 17**
- **Spring Boot 3.5.6**
- **Spring Cloud 2025.0.0** (Gateway, Eureka)
- **Spring Security** с JWT аутентификацией
- **Spring Data JPA** + H2 (in-memory)
- **WebFlux** (WebClient для межсервисного взаимодействия)
- **Resilience4j** (Retry, TimeLimiter)
- **MapStruct** (маппинг DTO)
- **Lombok**
- **Swagger/OpenAPI** (документация)
- **JUnit 5** + Mockito (тестирование)

## Ключевые возможности

### 1. Saga паттерн с компенсацией

- Двухшаговое подтверждение бронирования: PENDING → CONFIRMED
- Автоматическая компенсация при сбое: PENDING → CANCELLED с освобождением слота
- Логирование всех шагов с correlationId для трассировки

### 2. Идемпотентность операций

- IdempotencyRecord для отслеживания повторных запросов
- Защита от дублирования бронирований
- DLQ (Dead Letter Queue) для анализа сбоев

### 3. Алгоритм планирования загрузки

- Сортировка номеров по `timesBooked` (ASC) для равномерной загрузки
- Автоподбор номера через параметр `autoSelect`

### 4. Защита от race conditions

- Pessimistic locking (`PESSIMISTIC_WRITE`) для критических секций
- Isolation level `SERIALIZABLE` для подтверждения доступности

### 5. Устойчивость к сбоям

- Retry с экспоненциальной задержкой (3 попытки, 500ms)
- CircuitBreaker для защиты от каскадных сбоев
- Graceful degradation при недоступности Hotel Service

### 6. Сквозная трассировка

- X-Correlation-Id генерируется в Gateway
- MDC для логирования correlationId во всех сервисах

### 7. Защита INTERNAL endpoints

- X-Internal-Token для межсервисного взаимодействия
- InternalServiceFilter проверяет токен и устанавливает Authentication для Internal Service
- WebClient автоматически добавляет токен в заголовки запросов
- Все Internal endpoints защищены: `/v1/api/rooms/recommend`, `/v1/api/rooms/*/confirm-availability`, `/v1/api/rooms/confirm-booking`, `/v1/api/rooms/release`

### 8. Централизованное управление API путями

- Все URL-ы управляются через `ApiConstants` в shared модуле
- Единый префикс `/v1/api` для всех эндпоинтов
- Типобезопасность и консистентность URL-ов
- Легкость изменения версии API

**Для production рекомендуется:**

- Service Mesh с mTLS (Istio, Linkerd) для автоматической взаимной аутентификации
- Сетевая изоляция (Kubernetes NetworkPolicy, Docker private networks)
- Ротация токенов через секреты (K8s Secrets, AWS Secrets Manager)

## Архитектурные решения (ADR)

### 1. Saga Pattern вместо 2PC

**Решение:** Использовать оркестрацию Saga с компенсацией вместо двухфазного коммита (2PC).

**Обоснование:**

- **Проблема 2PC:** Требует блокировки ресурсов на всех сервисах, снижает доступность, плохо масштабируется
- **Преимущества Saga:**
  - Асинхронность - сервисы не блокируются
  - Высокая доступность - сбой одного сервиса не блокирует остальные
  - Простота масштабирования
- **Компромисс:** Eventual consistency вместо ACID гарантий
- **Реализация:**
  - PENDING → confirm availability → confirm booking → CONFIRMED
  - При сбое: компенсация через `releaseSlot()` → CANCELLED

**Альтернативы:**

- 2PC с XA транзакциями - отклонено из-за сложности и блокировок
- Choreography Saga - отклонено, т.к. оркестрация проще отслеживать

---

### 2. X-Internal-Token для межсервисного взаимодействия

**Решение:** Использовать простой токен в заголовке `X-Internal-Token` для защиты internal endpoints.

**Обоснование:**

- **Проблема:** Internal endpoints (`/rooms/recommend`, `/rooms/*/confirm-availability`, `/rooms/confirm-booking`, `/rooms/release`) не должны быть доступны извне
- **Преимущества:**
  - Простота реализации для учебного проекта
  - Не требует дополнительной инфраструктуры
- **Недостатки:**
  - Токен может быть скомпрометирован
  - Нет автоматической ротации

**Production рекомендации:**

- **Service Mesh с mTLS** (Istio, Linkerd) - автоматическая взаимная аутентификация
- **Сетевая изоляция** (Kubernetes NetworkPolicy) - доступ только внутри кластера
- **Ротация токенов** через Kubernetes Secrets или AWS Secrets Manager

**Альтернативы:**

- OAuth2 Client Credentials - избыточно для internal API
- mTLS - требует PKI инфраструктуры

---

### 3. Pessimistic Locking + SERIALIZABLE Isolation

**Решение:** Использовать пессимистические блокировки (`PESSIMISTIC_WRITE`) и уровень изоляции `SERIALIZABLE` для критичных операций.

**Обоснование:**

- **Проблема:** Race conditions при параллельном бронировании одного номера на одни даты
- **Преимущества:**
  - Гарантия отсутствия phantom reads
  - Защита от lost updates
  - Корректная работа при высокой нагрузке
- **Недостатки:**
  - Снижение производительности при высоком contention
  - Возможны deadlocks (минимизированы через порядок блокировок)

**Реализация:**

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("SELECT r FROM Room r WHERE r.id = :id")
Optional<Room> findByIdForUpdate(@Param("id") Long id);

@Transactional(isolation = Isolation.SERIALIZABLE)
public void confirmAvailability(Long roomId, ...) { ... }
```

**Альтернативы:**

- Optimistic locking с версионированием - отклонено, т.к. не предотвращает конфликты
- Distributed locks (Redis, Zookeeper) - избыточно для учебного проекта

---

### 4. Идемпотентность через requestId

**Решение:** Каждый запрос маркируется уникальным `requestId` (используется `correlationId`), повторные запросы отклоняются.

**Обоснование:**

- **Проблема:** Retry механизмы могут привести к дублированию операций
- **Преимущества:**
  - Безопасные повторы запросов
  - Защита от дубликатов при сетевых сбоях
- **Реализация:**
  - Таблица `idempotency_records` с уникальным индексом на `request_id`
  - Проверка перед выполнением операции
  - Сохранение результата (SUCCESS/FAILED)

**Альтернативы:**

- Генерация UUID на клиенте - требует изменений клиента
- Дедупликация по бизнес-полям - не работает для всех сценариев

## Установка и запуск

### Предварительные требования

- JDK 17+
- Maven 3.6+

### Сборка проекта

```bash
mvn clean install
```

### Конфигурация

#### Переменные окружения (опционально)

- **`INTERNAL_SERVICE_TOKEN`** - токен для межсервисного взаимодействия (по умолчанию: `dev-internal-secret-token-12345`)
  ```bash
  export INTERNAL_SERVICE_TOKEN=your-secure-token-here
  ```

**Важно:** В production используйте криптостойкий токен (например, UUID или сгенерированный через `openssl rand -hex 32`).

### Запуск сервисов (в указанном порядке)

#### 1. Eureka Server

```bash
cd eureka-server
mvn spring-boot:run
```

Проверка: http://localhost:8761

#### 2. Hotel Service

```bash
cd hotel-service
mvn spring-boot:run
```

Проверка: http://localhost:8082/swagger-ui.html

#### 3. Booking Service

```bash
cd booking-service
mvn spring-boot:run
```

Проверка: http://localhost:8083/swagger-ui.html

#### 4. Gateway

```bash
cd gateway
mvn spring-boot:run
```

Проверка: http://localhost:8080

## Тестирование API

### Postman коллекция

Для удобства тестирования всех эндпойнтов подготовлена Postman коллекция **`Hotel_Booking_System.postman_collection.json`**.

**Импорт коллекции:**

1. Откройте Postman
2. Нажмите **Import** в верхнем левом углу
3. Выберите файл `Hotel_Booking_System.postman_collection.json`
4. Коллекция появится в списке с готовыми запросами

**Структура коллекции:**

1. **Authentication** - регистрация и авторизация (admin/user)
2. **User Management (ADMIN)** - CRUD операции с пользователями
3. **Hotels (via Gateway)** - управление отелями
4. **Rooms (via Gateway)** - управление номерами
5. **Bookings (via Gateway)** - создание и управление бронированиями
6. **Direct Service Access** - прямой доступ к Swagger, H2 Console, Eureka

**Автоматизация:**

- После успешной авторизации JWT токен автоматически сохраняется в переменные коллекции
- Переменные `admin_token` и `user_token` используются для авторизации запросов
- Настроены три базовых URL: `gateway_url`, `hotel_service_url`, `booking_service_url`

**Порядок использования:**

1. Запустите все сервисы (Eureka, Hotel, Booking, Gateway)
2. Выполните запрос **"Login as Admin"** или **"Login as User"** из раздела **Authentication**
3. Используйте остальные запросы с автоматически подставленным токеном

## Использование API

### 1. Регистрация пользователя

```bash
POST http://localhost:8080/v1/api/user/register
Content-Type: application/json

{
  "username": "newuser",
  "password": "password123"
}
```

Ответ:

```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9...",
  "role": "USER"
}
```

### 2. Аутентификация (тестовые пользователи)

Предзаполненные пользователи:

- **admin** / **admin123** (роль ADMIN)
- **user1** / **user123** (роль USER)

```bash
POST http://localhost:8080/v1/api/user/auth
Content-Type: application/json

{
  "username": "user1",
  "password": "user123"
}
```

### 3. Получение списка отелей

```bash
GET http://localhost:8080/v1/api/hotels?page=0&size=20
Authorization: Bearer <token>
```

### 4. Получение доступных номеров

```bash
GET http://localhost:8080/v1/api/rooms?startDate=2025-10-25&endDate=2025-10-27&page=0&size=20
Authorization: Bearer <token>
```

### 5. Получение рекомендованных номеров (с сортировкой по загрузке)

```bash
GET http://localhost:8080/v1/api/rooms/recommend?startDate=2025-10-25&endDate=2025-10-27
Authorization: Bearer <token>
```

### 6. Создание бронирования (с указанием номера)

```bash
POST http://localhost:8080/v1/api/booking
Authorization: Bearer <token>
Content-Type: application/json

{
  "roomId": 1,
  "startDate": "2025-10-25",
  "endDate": "2025-10-27",
  "autoSelect": false
}
```

### 7. Создание бронирования (с автоподбором номера)

```bash
POST http://localhost:8080/v1/api/booking
Authorization: Bearer <token>
Content-Type: application/json

{
  "startDate": "2025-10-28",
  "endDate": "2025-10-30",
  "autoSelect": true
}
```

### 8. Просмотр истории бронирований

```bash
GET http://localhost:8080/v1/api/bookings?page=0&size=20
Authorization: Bearer <token>
```

### 9. Получение бронирования по ID

```bash
GET http://localhost:8080/v1/api/booking/1
Authorization: Bearer <token>
```

### 10. Отмена бронирования

```bash
DELETE http://localhost:8080/v1/api/booking/1
Authorization: Bearer <token>
```

## Административные операции (только ADMIN)

### Управление пользователями

#### Создание пользователя

```bash
POST http://localhost:8080/v1/api/user
Authorization: Bearer <admin-token>
Content-Type: application/json

{
  "username": "newuser",
  "password": "password123",
  "role": "USER"
}
```

#### Обновление пользователя

```bash
PATCH http://localhost:8080/v1/api/user/2
Authorization: Bearer <admin-token>
Content-Type: application/json

{
  "username": "updateduser",
  "password": "newpassword",
  "role": "ADMIN"
}
```

#### Получение пользователя по ID

```bash
GET http://localhost:8080/v1/api/user/1
Authorization: Bearer <admin-token>
```

#### Удаление пользователя

```bash
DELETE http://localhost:8080/v1/api/user/2
Authorization: Bearer <admin-token>
```

### Управление отелями

#### Создание отеля

```bash
POST http://localhost:8080/v1/api/hotels
Authorization: Bearer <admin-token>
Content-Type: application/json

{
  "name": "New Hotel",
  "address": "123 Street, City"
}
```

### Создание номера

```bash
POST http://localhost:8080/v1/api/rooms
Authorization: Bearer <admin-token>
Content-Type: application/json

{
  "hotelId": 1,
  "number": "104",
  "available": true,
  "timesBooked": 0
}
```

## Тестирование

### Запуск всех тестов

```bash
mvn test
```

### Запуск тестов конкретного модуля

```bash
cd hotel-service
mvn test

cd booking-service
mvn test
```

## Мониторинг и отладка

### Eureka Dashboard

http://localhost:8761

Просмотр зарегистрированных сервисов и их статусов.

### Swagger UI

- **Hotel Service**: http://localhost:8082/swagger-ui.html
- **Booking Service**: http://localhost:8083/swagger-ui.html

### H2 Console (БД в памяти)

- **Hotel Service**: http://localhost:8082/h2-console

  - URL: `jdbc:h2:mem:hoteldb`
  - Username: `sa`
  - Password: (пусто)

- **Booking Service**: http://localhost:8083/h2-console
  - URL: `jdbc:h2:mem:bookingdb`
  - Username: `sa`
  - Password: (пусто)

## Структура БД

### Hotel Service (hoteldb)

#### hotels

| Поле    | Тип          | Описание            |
| ------- | ------------ | ------------------- |
| id      | BIGINT (PK)  | Уникальный ID отеля |
| name    | VARCHAR(255) | Название отеля      |
| address | VARCHAR(255) | Адрес отеля         |

**Индексы:** Нет дополнительных (FK автоматически)

#### rooms

| Поле         | Тип          | Описание                                          |
| ------------ | ------------ | ------------------------------------------------- |
| id           | BIGINT (PK)  | Уникальный ID номера                              |
| hotel_id     | BIGINT (FK)  | ID отеля                                          |
| number       | VARCHAR(255) | Номер комнаты                                     |
| available    | BOOLEAN      | Операционная доступность (не для бронирования)    |
| times_booked | INTEGER      | Счетчик бронирований (для алгоритма балансировки) |

**Индексы:** Нет дополнительных (FK автоматически)

#### room_slots

| Поле       | Тип          | Описание                                    |
| ---------- | ------------ | ------------------------------------------- |
| id         | BIGINT (PK)  | Уникальный ID слота                         |
| room_id    | BIGINT (FK)  | ID номера                                   |
| start_date | DATE         | Дата начала бронирования                    |
| end_date   | DATE         | Дата окончания бронирования                 |
| request_id | VARCHAR(255) | Корреляционный ID запроса (идемпотентность) |
| status     | VARCHAR(50)  | Статус слота: PENDING/CONFIRMED/CANCELLED   |
| created_at | TIMESTAMP    | Время создания записи                       |

**Индексы:**

- Уникальный: `(room_id, request_id)` - защита от дубликатов
- `idx_room_dates`: `(room_id, start_date, end_date)` - оптимизация поиска конфликтов

#### idempotency_records

| Поле          | Тип          | Описание                        |
| ------------- | ------------ | ------------------------------- |
| id            | BIGINT (PK)  | Уникальный ID записи            |
| request_id    | VARCHAR(255) | Уникальный ID запроса           |
| payload       | TEXT         | JSON тело запроса               |
| status        | VARCHAR(50)  | SUCCESS/FAILED/PENDING          |
| created_at    | TIMESTAMP    | Время первой обработки          |
| error_message | VARCHAR(255) | Сообщение об ошибке (если есть) |

**Индексы:**

- Уникальный: `request_id` - быстрая проверка дубликатов

---

### Booking Service (bookingdb)

#### users

| Поле     | Тип          | Описание                   |
| -------- | ------------ | -------------------------- |
| id       | BIGINT (PK)  | Уникальный ID пользователя |
| username | VARCHAR(255) | Логин (уникальный)         |
| password | VARCHAR(255) | BCrypt хэш пароля          |
| role     | VARCHAR(50)  | Роль: USER или ADMIN       |

**Индексы:**

- Уникальный: `username`

#### bookings

| Поле           | Тип          | Описание                                  |
| -------------- | ------------ | ----------------------------------------- |
| id             | BIGINT (PK)  | Уникальный ID бронирования                |
| user_id        | BIGINT (FK)  | ID пользователя                           |
| room_id        | BIGINT       | ID номера (reference в Hotel Service)     |
| start_date     | DATE         | Дата начала                               |
| end_date       | DATE         | Дата окончания                            |
| status         | VARCHAR(50)  | PENDING/CONFIRMED/CANCELLED               |
| created_at     | TIMESTAMP    | Время создания                            |
| correlation_id | VARCHAR(255) | ID для трассировки Saga и идемпотентности |

**Индексы:**

- Уникальный: `correlation_id` - защита от дублирования бронирований
- `idx_user_id`: `user_id` - быстрая выборка бронирований пользователя

#### idempotency_records

Структура аналогична Hotel Service.

---

### Назначение специальных полей

**`correlation_id` (bookings):**

- Используется как `requestId` для идемпотентности
- Прослеживается через все шаги Saga
- Логируется в MDC для трассировки запросов

**`request_id` (room_slots):**

- Связывает слот с конкретным запросом бронирования
- Позволяет повторно обрабатывать запрос без создания дубликатов
- Используется для компенсации при отмене

**`times_booked` (rooms):**

- Счетчик успешных бронирований номера
- Используется алгоритмом автоподбора для равномерной загрузки
- Инкрементируется при `confirmBooking()`, декрементируется при отмене CONFIRMED бронирования

**`available` (rooms):**

- **НЕ используется** для проверки занятости по датам
- Отражает операционную доступность (ремонт, вывод из эксплуатации)
- Занятость определяется через `room_slots` по датам

## Логирование

Все сервисы логируют события с correlationId для трассировки запросов:

```
[correlationId] Сообщение лога
```

Пример:

```
[a3f5b7c9-...] Starting booking saga for user: 2, correlationId: a3f5b7c9-...
[a3f5b7c9-...] Room availability confirmed for correlationId: a3f5b7c9-...
[a3f5b7c9-...] Booking confirmed for correlationId: a3f5b7c9-...
```

## Обработка ошибок

Все ошибки возвращаются в единообразном формате:

```json
{
  "status": 409,
  "message": "Room is already booked for the selected dates",
  "timestamp": "2025-10-20T12:34:56"
}
```

Коды ответов:

- **200** - Успех
- **201** - Создан
- **204** - Нет содержимого (успешное удаление)
- **400** - Некорректный запрос
- **401** - Неавторизован
- **403** - Доступ запрещен
- **404** - Не найдено
- **409** - Конфликт (номер занят, дубликат запроса)
- **500** - Внутренняя ошибка сервера

## Сценарии тестирования

### Позитивный сценарий

1. Регистрация пользователя → получение JWT
2. Получение списка доступных номеров
3. Создание бронирования (с указанием номера или автоподбором)
4. Просмотр истории бронирований
5. Отмена бронирования

### Негативные сценарии

1. Попытка бронирования уже занятого номера → 409 Conflict
2. Попытка доступа к чужому бронированию → 403 Forbidden
3. Попытка создания отеля пользователем (не ADMIN) → 403 Forbidden
4. Попытка бронирования без токена → 401 Unauthorized
5. Сбой Hotel Service → компенсация, статус CANCELLED

### Тестирование идемпотентности

1. Повторная отправка одного и того же запроса → отклонение дубликата
2. Повторное подтверждение доступности номера → игнорирование

### Тестирование алгоритма планирования

1. Создание нескольких бронирований с autoSelect
2. Проверка, что номера выбираются с наименьшим timesBooked
3. Проверка, что timesBooked инкрементируется после каждого бронирования

## Лицензия

Проект разработан в учебных целях.

## Автор

Система бронирования отелей - курсовой проект по микросервисной архитектуре на Spring Boot.
