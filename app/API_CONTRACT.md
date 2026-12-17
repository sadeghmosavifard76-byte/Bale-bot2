# Bazoyar Bot Server API Contract

Version: `1.0`  
Transport: **HTTPS only** (`http://`, embedded URL credentials, query parameters in base URL, and private/loopback/link-local hosts are rejected by the Android client).  
Authentication: **All endpoints** require the HTTP header:

```
Authorization: Bearer <serverAdminKey>
```

---

## Global Response Rules (Strict JSON Contract)

1. **Success criterion**: A response is considered successful **only** when HTTP status is `2xx` **AND** the response body is valid JSON with `"ok": true` (boolean).
   - For backwards compatibility with pre-sync legacy servers, `GET /api/knowledge`, `GET /api/orders`, and `GET /api/stats` also accept valid JSON objects containing their expected payload key (`items`, `orders`, `stats`) as long as `"ok"` is not explicitly `false`, **until** the server advertises `"sync"` in `GET /api/health -> features`. All new endpoints (`/api/health`, `/api/sync`, `/api/media`, `/api/messages/send`, `/api/broadcasts`) strictly enforce `"ok": true`.
2. **Error response format**:
   ```json
   {
     "ok": false,
     "error": "Human-readable error description"
   }
   ```
3. **Security / Zero-Secret Policy**:
   - **NEVER** send or accept sensitive credentials over `/api/sync` or backups:
     - `botToken`
     - `serverAdminKey`
     - `geminiApiKey`, `gapGptApiKey`, `websiteApiKey`, `websiteApiSecret`
     - `paymentProviderToken`, `zarinpalMerchantId`, `idpayApiKey`
   - Sensitive customer fields stored locally with Android Keystore AES-256-GCM (`mobileEncrypted`, `landlineEncrypted`, `primaryAddressEncrypted`, `shippingAddressEncrypted`) MUST NOT be exported raw over sync; only masked/display summaries or non-sensitive order delivery notes are transmitted unless specifically captured on server.
4. **Timestamps**: ISO-8601 UTC string (`yyyy-MM-dd'T'HH:mm:ss.SSS'Z'`).
5. **Identifiers & Idempotency**:
   - Every record uses a canonical UUID v4 `id`.
   - Every mutation operation carries a unique UUID v4 `opId`. Repeating the same `opId` MUST return `"applied"` idempotently without duplicating records, messages, or broadcasts.

---

## Endpoints

### 1. `GET /api/health`
Returns server status, protocol version, enabled capability flags, and whether the Bale bot polling/webhook runner is active on the server.

**Response (`200 OK`)**:
```json
{
  "ok": true,
  "version": "2.1.0",
  "features": ["sync", "media", "send", "voice", "broadcast"],
  "botRunning": true,
  "uptime": "14h 22m"
}
```
| Field | Type | Required | Description |
|---|---|---|---|
| `ok` | boolean | Yes | Must be `true` |
| `version` | string | Yes | Server API/bot version |
| `features` | string[] | Yes | Supported modules from: `sync`, `media`, `send`, `voice`, `broadcast` |
| `botRunning` | boolean | Yes | `true` if server is actively polling/answering Bale updates |
| `uptime` | string | No | Optional server uptime display |

> **Feature Gate Rule**: Any feature omitted from `features` is shown in the app as «هنوز روی سرور فعال نیست» and its outbound/sync queue items remain queued on the phone until the server enables that feature. While `"sync"` is absent, knowledge mutations continue using legacy `PUT/DELETE /api/knowledge/{id}`.

---

### 2. `GET /api/sync?cursor=<cursor>`
Incremental cursor-based pull of server changes (including products or knowledge added on the server via Bale DM). Pass empty/omitted `cursor` for initial full snapshot.

**Response (`200 OK`)**:
```json
{
  "ok": true,
  "cursor": "2026-12-17T12:30:00.000Z#42",
  "hasMore": false,
  "changes": [
    {
      "collection": "products",
      "id": "550e8400-e29b-41d4-a716-446655440000",
      "deleted": false,
      "updatedAt": "2026-12-17T12:25:10.000Z",
      "data": { }
    }
  ]
}
```
| Field | Type | Required | Description |
|---|---|---|---|
| `ok` | boolean | Yes | Must be `true` |
| `cursor` | string | Yes | Opaque next cursor token to store and pass on next pull |
| `hasMore` | boolean | Yes | If `true`, client immediately loops with returned `cursor` |
| `changes` | array | Yes | Ordered delta records |
| `changes[].collection` | string | Yes | One of the 13 collection names below |
| `changes[].id` | string (UUID) | Yes | Canonical record UUID |
| `changes[].deleted` | boolean | Yes | Tombstone flag (`true` removes local record) |
| `changes[].updatedAt` | string (ISO-8601) | Yes | Server modification timestamp |
| `changes[].data` | object | Conditional | Record payload when `deleted == false` |

---

### 3. `POST /api/sync`
Batch push of queued phone mutations (`put` or `delete`) with optimistic concurrency check via `baseUpdatedAt`.

**Request Body**:
```json
{
  "ops": [
    {
      "opId": "a1b2c3d4-0000-4000-8000-000000000001",
      "collection": "products",
      "id": "550e8400-e29b-41d4-a716-446655440000",
      "op": "put",
      "baseUpdatedAt": "2026-12-17T10:00:00.000Z",
      "data": { }
    }
  ]
}
```
**Response (`200 OK`)**:
```json
{
  "ok": true,
  "results": [
    {
      "opId": "a1b2c3d4-0000-4000-8000-000000000001",
      "status": "applied",
      "updatedAt": "2026-12-17T12:40:00.000Z",
      "data": { },
      "error": ""
    }
  ]
}
```
| Result `status` | Server Condition | Client Action |
|---|---|---|
| `"applied"` | Server accepted mutation (or `opId` already processed) | Remove from `sync_outbox`, save returned `updatedAt` in `sync_id_map` |
| `"conflict"` | Server record was modified after `baseUpdatedAt` | Remove auto-retry, insert into `sync_conflicts` preserving BOTH `localJson` and server `data` (`serverJson`) for manager selection — **never overwrite silently** |
| `"rejected"` | Validation/schema error (`error` message explains cause) | Keep/mark `ERROR` in `sync_outbox` with human-readable Persian error |

---

### 4. `POST /api/media`
Uploads an image or audio asset before referencing its `mediaId` in `products`, `auto_rules`, `messages`, or `broadcasts`.  
- Encoding: `multipart/form-data` with part name `file` (max **10 MB** = `10,485,760` bytes).
- Requires `"media"` in `GET /api/health -> features`.

**Response (`200 OK`)**:
```json
{
  "ok": true,
  "mediaId": "med_9c8d7e6f5a4b"
}
```

---

### 5. `GET /api/media/{mediaId}`
Downloads previously uploaded or server-captured media binary bytes.
- Response: Raw binary stream (`image/jpeg`, `image/png`, `audio/ogg`, etc.).

---

### 6. `POST /api/messages/send`
Sends a manager message or voice note through the server Bale bot (used when `ResponderMode == SERVER` or when server messaging is preferred). Requires `"send"` in `features` (and `"voice"` if `asVoice == true`).

**Request Body**:
```json
{
  "opId": "b1c2d3e4-0000-4000-8000-000000000002",
  "chatId": "123456789",
  "text": "سلام، محصول آماده ارسال است.",
  "mediaId": null,
  "asVoice": false
}
```
**Response (`200 OK`)**:
```json
{
  "ok": true,
  "messageId": 98765,
  "sentAt": "2026-12-17T12:41:00.000Z"
}
```

---

### 7. `POST /api/broadcasts` & `GET /api/broadcasts/{id}`
Dispatches and polls server-executed broadcast campaigns. Requires `"broadcast"` in `features`.

**POST Request Body**:
```json
{
  "opId": "c1d2e3f4-0000-4000-8000-000000000003",
  "id": "d4e5f6a7-0000-4000-8000-000000000004",
  "title": "فروش ویژه چرم پاییزی",
  "messageText": "تخفیف ۱۵٪ تا پایان هفته",
  "category": "ALL",
  "mediaId": null,
  "paymentUrl": "https://zarinp.al/example",
  "rateLimitMs": 500
}
```
**POST / GET Response (`200 OK`)**:
```json
{
  "ok": true,
  "id": "d4e5f6a7-0000-4000-8000-000000000004",
  "status": "SENDING",
  "recipientCount": 120,
  "deliveredCount": 45,
  "failedCount": 1,
  "error": ""
}
```

---

### 8. `GET /api/orders` & `GET /api/stats`
Direct read endpoints for live server orders and store KPIs (including `topProducts`, `totalOrders`, `paidOrders`, `pendingOrders`, `totalRevenueToman`, `totalMessages`, `totalCustomers`, `botRunning`).

---

### 9. Legacy Knowledge Endpoints (Fallback when `"sync"` not in `health.features`)
- `GET /api/knowledge`
- `PUT /api/knowledge/{id}` → `{ "type": "product|faq|rule", "title": "", "content": "", "price": null, "active": true, "updatedAt": "" }`
- `DELETE /api/knowledge/{id}`

---

## 13 Sync Collection Schemas (`collection` -> `data`)

All records include `id` (UUID) at the change/op envelope level, plus `updatedAt` (ISO-8601 UTC).

### 1) `products`
| Field | Type | Required | Notes |
|---|---|---|---|
| `title` | string | Yes | Product name |
| `category` | string | Yes | `ProductCategory` enum (`BAGS_WOMEN`, `BAGS_MEN`, `SHOES_FORMAL`, `SHOES_CASUAL`, `WALLETS`, `BELTS`, `GIFT_SETS`, `CARE`) |
| `leatherType` | string | Yes | `LeatherType` enum (`COWHIDE`, `GOATSKIN`, `CAMEL`, `NUBUCK`, `SUEDE`) |
| `priceToman` | integer | Yes | `>= 0` |
| `stockCount` | integer | Yes | `>= 0` |
| `sizes` | string | No | Comma-separated sizes |
| `colors` | string | No | Comma-separated colors |
| `description` | string | No | Full Persian product description |
| `mediaId` | string? | No | Uploaded media ID (`POST /api/media`) for product photo |
| `imageUrl` | string? | No | Sanitized external URL or Bale `file_path` (no bot token) |
| `paymentUrl` | string? | No | Direct checkout URL |
| `featured` | boolean | Yes | Highlighted flag |
| `createdAt` | string (ISO-8601) | No | Creation timestamp |

### 2) `knowledge`
Represents both knowledge folders (`kind = "folder"`) and knowledge entries (`kind = "item"`).

When `kind == "folder"`:
| Field | Type | Required | Notes |
|---|---|---|---|
| `kind` | string | Yes | `"folder"` |
| `name` | string | Yes | Folder display title (e.g. `محصولات`) |
| `slug` | string | Yes | Unique slug (`products`, `shipping`, etc.) |
| `description` | string | No | Folder description |
| `isSystem` | boolean | Yes | Built-in vs custom folder |
| `sortOrder` | integer | Yes | Sort weight |

When `kind == "item"` (default if `kind` omitted):
| Field | Type | Required | Notes |
|---|---|---|---|
| `kind` | string | Yes | `"item"` |
| `folderId` | string | Yes | Target folder ID or slug |
| `folderSlug` | string | No | Folder slug (`products`, `pricing`, `shipping`, `payment`, `warranty`, `sizing`, `care`, `policies`, `faq`) |
| `title` | string | Yes | Item heading |
| `content` | string | Yes | Knowledge body |
| `keywords` | string | No | Comma-separated match keywords |
| `sourceType` | string | No | `TEXT`, `VOICE`, `MIGRATED`, `GROUP_ADMIN_TEACH`, `GROUP_LEARNED`, `BALE_DM` |
| `version` | integer | Yes | Monotonic version (`>= 1`) |
| `enabled` | boolean | Yes | Active in bot RAG/prompt |
| `createdAt` | string (ISO-8601) | No | Creation timestamp |

### 3) `sales_settings` (singleton id `"default"`)
| Field | Type | Required | Notes |
|---|---|---|---|
| `shopName` | string | Yes | Store display name |
| `welcomeMessage` | string | Yes | Greeting/tone template |
| `botUsername` | string | No | Bot `@username` without token |
| `botDisplayName` | string | No | Bot name |
| `responderMode` | string | Yes | `SERVER`, `PHONE`, or `AUTO_FAILOVER` |
| `aiAutoAssistEnabled` | boolean | Yes | AI reply toggle |
| `customRulesEnabled` | boolean | Yes | Keyword auto-rule toggle |
| `smartCatalogPhotoReplyEnabled` | boolean | Yes | Auto send matching product photo |
| `inlineButtonsEnabled` | boolean | Yes | Inline reply keyboards enabled |
| `autoSendPaymentInfoEnabled` | boolean | Yes | Attach payment options automatically |
| `needsDiscoveryEnabled` | boolean | Yes | Structured discovery questions toggle |
| `needsDiscoveryMaxQuestions` | integer | Yes | `1..6` |
| `needsDiscoveryQuestionsJson` | string | No | JSON array of custom needs-discovery questions |
| `persistentKeyboardJson` | string | No | JSON array/layout of Bale persistent keyboard rows |
| `followUpEnabled` | boolean | Yes | Automated follow-up toggle |
| `followUpMaxCount` | integer | Yes | `1..6` |
| `followUpIntervalsMinutesCsv` | string | No | Delay schedule CSV |
| `birthdayReminderEnabled` | boolean | Yes | Jalali birthday reminders |
| `birthdayReminderDaysBefore` | integer | Yes | `0..30` |

### 4) `voice_settings` (singleton id `"default"`)
| Field | Type | Required | Notes |
|---|---|---|---|
| `autoVoiceReplyEnabled` | boolean | Yes | Reply with voice in Bale |
| `ttsProvider` | string | Yes | `OPENAI_COMPATIBLE`, `DIRECT_GEMINI`, `FIREBASE_GEMINI` |
| `ttsModel` | string | Yes | TTS model ID |
| `ttsVoiceName` | string | Yes | Speaker voice identifier |
| `ttsStyleInstruction` | string | No | Persian speaking style prompt |
| `ttsSpeed` | number | Yes | `0.5..2.0` |
| `ttsAllowFallback` | boolean | Yes | Allow fallback TTS provider |
| *(Excluded)* | — | — | **Never** include `geminiApiKey` or `gapGptApiKey` |

### 5) `payment_methods`
Two record shapes (`kind = "config"` singleton or `kind = "payment_link"`):

When `kind == "config"` (singleton):
| Field | Type | Required | Notes |
|---|---|---|---|
| `kind` | string | Yes | `"config"` |
| `cardNumber` | string | No | Optional card number for card-to-card payments |
| `cardOwnerName` | string | No | Optional card owner full name |
| `defaultCardOrGateway` | string | No | Non-secret display label or URL |
| `baleWalletEnabled` | boolean | Yes | Gateway toggle |
| `snappPayEnabled` | boolean | Yes | Gateway toggle |
| `torobPayEnabled` | boolean | Yes | Gateway toggle |
| `digiPayEnabled` | boolean | Yes | Gateway toggle |
| `zarinpalEnabled` | boolean | Yes | Gateway toggle |
| `idpayEnabled` | boolean | Yes | Gateway toggle |
| `customLinkEnabled` | boolean | Yes | Gateway toggle |
| `cardToCardEnabled` | boolean | Yes | Gateway toggle |
| `snappPayUrl` | string | No | Merchant URL |
| `torobPayUrl` | string | No | Merchant URL |
| `digiPayUrl` | string | No | Merchant URL |
| `zarinpalManualUrl` | string | No | Manual static Zarinpal link |
| `idpayManualUrl` | string | No | Manual static IDPay link |
| *(Excluded)* | — | — | **Never** include `botToken`, `serverAdminKey`, `geminiApiKey`, `gapGptApiKey`, `websiteApiKey`, `websiteApiSecret`, `paymentProviderToken`, `zarinpalMerchantId`, `idpayApiKey` |

When `kind == "payment_link"`:
| Field | Type | Required | Notes |
|---|---|---|---|
| `kind` | string | Yes | `"payment_link"` |
| `title` | string | Yes | Invoice/link title |
| `customerName` | string | No | Display label |
| `customerChatId` | string | Yes | Bale chatId |
| `productName` | string | No | Linked product |
| `amountToman` | integer | Yes | `>= 0` |
| `gatewayType` | string | Yes | `GatewayType` enum |
| `url` | string | Yes | Payment URL (sanitized) |
| `trackingCode` | string | No | Tracking ID |
| `status` | string | Yes | `PENDING`, `PAID`, `CONFIRMED`, `SHIPPED`, `EXPIRED` |

### 6) `templates`
| Field | Type | Required | Notes |
|---|---|---|---|
| `title` | string | Yes | Template title |
| `category` | string | Yes | Group/category label |
| `body` | string | Yes | Message body text |

### 7) `auto_rules`
| Field | Type | Required | Notes |
|---|---|---|---|
| `title` | string | Yes | Rule title |
| `keywords` | string | Yes | Comma/newline separated triggers |
| `matchType` | string | Yes | `CONTAINS`, `EXACT`, `STARTS_WITH` |
| `category` | string | Yes | `SALES`, `SIZING`, `LEATHER_CARE`, `SHIPPING`, `PAYMENT`, `GENERAL` |
| `replyText` | string | Yes | Automated reply text |
| `paymentLink` | string? | No | Optional payment URL |
| `mediaId` | string? | No | Uploaded media ID for photo rule |
| `photoUrl` | string? | No | Sanitized URL or Bale `file_path` |
| `active` | boolean | Yes | Enabled toggle |
| `triggerCount` | integer | Yes | Historical match count |

### 8) `customers`
| Field | Type | Required | Notes |
|---|---|---|---|
| `chatId` | string | Yes | Bale chat identifier |
| `customerCode` | string | Yes | Store readable customer code (`EC-XXXX`) |
| `fullName` | string | No | Display name |
| `baleUsername` | string | No | Username without `@` |
| `segment` | string | No | Contact segment (`VIP`, `BAGS`, `SHOES`, `CHANNEL`, `GENERAL`) |
| `funnelStage` | string | No | `NEW_LEAD`, `NEEDS_DISCOVERY`, `PRODUCT_INTEREST`, `ORDER_INTAKE`, `AWAITING_PAYMENT`, `PAID_CUSTOMER`, `LOST_OR_COLD` |
| `hotnessScore` | integer | No | `0..100` |
| `viewedProductsJson` | string | No | JSON array of product titles |
| `managerNotes` | string | No | Internal CRM notes |
| `birthdayOptIn` | boolean | No | Permission flag |
| `birthDateJalali` | string | No | `YYYY/MM/DD` Jalali |
| `leatherPreference` | string | No | Preference notes |
| *(Excluded)* | — | — | **Never** include `mobileEncrypted`, `landlineEncrypted`, `primaryAddressEncrypted`, `savedAddressesEncrypted` |

### 9) `messages`
| Field | Type | Required | Notes |
|---|---|---|---|
| `messageKey` | string | Yes | Unique composite key |
| `updateId` | integer | Yes | Bale update ID (`0` for manual outbound) |
| `messageId` | integer | Yes | Bale message ID |
| `chatId` | string | Yes | Bale chat ID |
| `senderName` | string | No | Sender display name |
| `senderUsername` | string | No | Sender username |
| `text` | string | Yes | Message text |
| `photoFileId` | string? | No | Bale photo `file_id` |
| `mediaId` | string? | No | Server `/api/media/{mediaId}` |
| `voiceFileId` | string? | No | Bale voice `file_id` |
| `voiceDurationSec` | integer | Yes | Duration in seconds |
| `dateEpochSeconds` | integer | Yes | Unix epoch seconds |
| `matchedRuleTitle` | string? | No | Matched auto-rule title |
| `autoReplied` | boolean | Yes | Whether bot auto-replied |
| `fromSeller` | boolean | Yes | Outbound vs inbound |
| `replySource` | string | No | `AUTO_RULE`, `AI_AUTO`, `SELLER_MANUAL`, `VOICE`, `SERVER` |

### 10) `orders`
| Field | Type | Required | Notes |
|---|---|---|---|
| `orderCode` | string | Yes | Readable order code |
| `chatId` | string | Yes | Customer Bale chat ID |
| `customerCode` | string | Yes | Readable customer code (`EC-XXXX`) |
| `customerName` | string | No | Customer display name |
| `productId` | string | No | Product UUID |
| `productTitle` | string | Yes | Product name |
| `selectedColor` | string | No | Chosen color |
| `selectedSize` | string | No | Chosen size |
| `quantity` | integer | Yes | `>= 1` |
| `unitPriceToman` | integer | Yes | `>= 0` |
| `totalPriceToman` | integer | Yes | `>= 0` |
| `paymentGateway` | string | No | Gateway label/enum |
| `trackingCode` | string | No | Payment/shipping tracking code |
| `status` | string | Yes | `DRAFT_INTAKE`, `CONFIRMED_AWAITING_PAYMENT`, `PAID`, `PREPARING`, `SHIPPED`, `DELIVERED`, `CANCELLED` |
| `deliveryNote` | string | No | Masked or logistics note (no raw plaintext address/mobile synced from encrypted phone fields) |
| `createdAt` | string (ISO-8601) | No | Order timestamp |

### 11) `followups`
| Field | Type | Required | Notes |
|---|---|---|---|
| `chatId` | string | Yes | Customer chat ID |
| `customerCode` | string | No | Readable customer code |
| `customerName` | string | No | Customer name |
| `status` | string | Yes | `ACTIVE`, `STOPPED_BY_CUSTOMER_REPLY`, `STOPPED_BY_PURCHASE`, `STOPPED_MANUALLY`, `COMPLETED` |
| `stepIndex` | integer | Yes | Current chain index |
| `sentCount` | integer | Yes | Reminders already sent |
| `lastBotReplyEpochMs` | integer | Yes | Timestamp ms |
| `nextDueEpochMs` | integer | Yes | Scheduled due timestamp ms |
| `lastSentText` | string | No | Latest reminder text |
| `previousMessagesJson` | string | No | JSON string array |
| `productContext` | string | No | Discussed product title |

### 12) `broadcasts`
| Field | Type | Required | Notes |
|---|---|---|---|
| `title` | string | Yes | Campaign title |
| `messageText` | string | Yes | Broadcast body |
| `category` | string | Yes | Segment filter (`ALL`, `VIP`, `BAGS`, `SHOES`, `CHANNEL`, `GENERAL`) |
| `hasPhoto` | boolean | Yes | Whether photo attached |
| `photoLabel` | string | No | Photo note/mediaId |
| `paymentUrl` | string | No | Optional CTA link |
| `recipientCount` | integer | Yes | Total audience |
| `deliveredCount` | integer | Yes | Delivered count |
| `failedCount` | integer | Yes | Failed count |
| `status` | string | Yes | `DRAFT`, `SENT`, `PARTIAL`, `FAILED` |
| `createdAt` | string (ISO-8601) | No | Created timestamp |

### 13) `channels`
Covers channel publishing configuration singleton (`kind = "channel_config"`) and per-group assistant settings (`kind = "group_config"`).

When `kind == "channel_config"`:
| Field | Type | Required | Notes |
|---|---|---|---|
| `kind` | string | Yes | `"channel_config"` |
| `productSourceChannels` | string | No | Comma/newline channel list |
| `autoImportChannelProductsEnabled` | boolean | Yes | Auto-extract channel posts |
| `publishTargetChannel` | string | No | Target Bale `@channel` or ID |
| `autoPublishChannelProductsEnabled` | boolean | Yes | Auto-publish new products |
| `channelPostButtonsJson` | string | No | JSON button template |

When `kind == "group_config"`:
| Field | Type | Required | Notes |
|---|---|---|---|
| `kind` | string | Yes | `"group_config"` |
| `chatId` | string | Yes | Group Bale chat ID |
| `chatTitle` | string | No | Group title |
| `chatType` | string | Yes | `group` or `supergroup` |
| `mode` | string | Yes | `SELLER` or `TEAM_ASSISTANT` |
| `isAuthorizedTeamGroup` | boolean | Yes | Allowlist flag |
| `conversationLearningEnabled` | boolean | Yes | Learning opt-in flag |
| `admins` | array | No | Array of `{ "id", "identifier", "displayName" }` |
