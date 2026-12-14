package com.example.util

import com.example.data.model.AutoReplyRule
import com.example.data.model.BotSettings
import com.example.data.model.BroadcastCampaign
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.formatToman
import com.example.data.remote.BaleFileReference
import java.net.URI

object HtmlExporter {

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun safeText(text: String?): String =
        escapeHtml(SecretMasker.sanitizeText(text))

    /**
     * Strictly permits only valid https:// URLs with a non-blank host and NO Bale bot token.
     * Blocks javascript:, data:, file:, cleartext http://, and any /bot<token>/ URLs.
     */
    fun safeHttpsUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        if (BaleFileReference.containsBotToken(trimmed)) return null
        return runCatching {
            val uri = URI(trimmed)
            if (uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
                trimmed
            } else {
                null
            }
        }.getOrNull()
    }

    fun generateDashboardHtml(
        settings: BotSettings,
        products: List<LeatherProduct>,
        autoReplies: List<AutoReplyRule>,
        paymentLinks: List<PaymentLink>,
        broadcasts: List<BroadcastCampaign>
    ): String {
        val totalAutoReplyHits = autoReplies.sumOf { it.triggerCount }
        val activeRulesCount = autoReplies.count { it.active }
        val paidLinksCount = paymentLinks.count { it.status == "PAID" }
        val shopName = safeText(settings.shopName.ifBlank { "بازویار" })

        val productCards = products.joinToString("\n") { p ->
            val safePay = safeHttpsUrl(p.paymentUrl)
            val payBtn = if (safePay != null) {
                """<a class="btn" href="${escapeHtml(safePay)}" target="_blank" rel="noopener noreferrer">لینک پرداخت</a>"""
            } else ""
            """
            <article class="card product-item" data-cat="${safeText(p.categoryEnum().faLabel)}" data-search="${safeText("${p.title} ${p.categoryEnum().faLabel} ${p.leatherTypeEnum().faLabel} ${p.colors}")}">
              <div class="badge">${safeText(p.categoryEnum().faLabel)} • ${safeText(p.leatherTypeEnum().faLabel)}</div>
              <h3>${safeText(p.title)}</h3>
              <p>${safeText(p.description)}</p>
              <div class="meta">سایز: ${safeText(p.sizes.ifBlank { "تک‌سایز" })} | رنگ: ${safeText(p.colors.ifBlank { "عسلی" })} | موجودی: ${p.stockCount}</div>
              <div class="price">${safeText(formatToman(p.priceToman))}</div>
              $payBtn
            </article>
            """.trimIndent()
        }

        val ruleRows = autoReplies.joinToString("\n") { r ->
            """
            <tr>
              <td>${safeText(r.title)}</td>
              <td>${safeText(r.keywords)}</td>
              <td>${safeText(r.categoryEnum().faLabel)}</td>
              <td>${if (r.active) "فعال" else "غیرفعال"}</td>
              <td><strong>${r.triggerCount}</strong></td>
            </tr>
            """.trimIndent()
        }

        val paymentRows = paymentLinks.joinToString("\n") { l ->
            """
            <tr>
              <td>${safeText(l.title)}</td>
              <td>${safeText(l.customerName.ifBlank { "-" })}</td>
              <td>${safeText(formatToman(l.amountToman))}</td>
              <td>${safeText(l.gatewayEnum().faLabel)}</td>
              <td>${safeText(l.statusEnum().faLabel)}</td>
            </tr>
            """.trimIndent()
        }

        return """
<!DOCTYPE html>
<html lang="fa" dir="rtl">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>پنل مدیریت ربات بله | $shopName</title>
  <style>
    :root { --bg:#F3F8F7; --card:#FFFFFF; --primary:#0A665C; --gold:#B57B14; --gold-bg:#FFE7B8; --teal-bg:#CCF2EC; --ink:#0B1F1E; --muted:#3D5754; --border:#BFD1CE; }
    * { box-sizing:border-box; font-family:Vazirmatn, Tahoma, sans-serif; }
    body { margin:0; background:var(--bg); color:var(--ink); padding:20px; }
    header { background:linear-gradient(135deg,#072629,#0D5C54); color:#fff; padding:24px; border-radius:24px; margin-bottom:20px; }
    header h1 { margin:0 0 8px 0; font-size:24px; }
    .kpis { display:grid; grid-template-columns:repeat(auto-fit,minmax(160px,1fr)); gap:12px; margin-bottom:20px; }
    .kpi { background:var(--card); border:1px solid var(--border); border-radius:18px; padding:16px; }
    .kpi strong { display:block; font-size:22px; color:var(--primary); margin-top:6px; }
    .toolbar { display:flex; flex-wrap:wrap; gap:10px; margin-bottom:16px; }
    input[type=search] { flex:1; min-width:220px; padding:12px 14px; border-radius:12px; border:1px solid var(--border); background:#fff; }
    .grid { display:grid; grid-template-columns:repeat(auto-fill,minmax(260px,1fr)); gap:14px; margin-bottom:24px; }
    .card { background:var(--card); border:1px solid var(--border); border-radius:18px; padding:16px; }
    .badge { display:inline-block; background:var(--gold-bg); color:#382300; padding:4px 10px; border-radius:99px; font-size:12px; margin-bottom:8px; }
    .price { font-weight:bold; color:var(--primary); margin:10px 0; font-size:16px; }
    .meta { color:var(--muted); font-size:12px; }
    .btn { display:inline-block; background:var(--primary); color:#fff; text-decoration:none; padding:8px 14px; border-radius:12px; font-size:13px; }
    table { width:100%; border-collapse:collapse; background:var(--card); border-radius:14px; overflow:hidden; margin-bottom:24px; border:1px solid var(--border); }
    th, td { padding:10px 12px; border-bottom:1px solid var(--border); text-align:right; font-size:13px; }
    th { background:var(--teal-bg); color:#00201C; }
    h2 { color:var(--primary); margin-top:24px; }
  </style>
</head>
<body>
  <header>
    <h1>$shopName — گزارش و کاتالوگ ربات بله</h1>
    <div>ربات متصل: ${safeText(settings.botUsername.ifBlank { "در انتظار تنظیم توکن" })} | مشاور هوش مصنوعی: ${if (settings.aiAutoAssistEnabled) "فعال" else "غیرفعال"}</div>
  </header>

  <section class="kpis">
    <div class="kpi">محصولات چرم<strong>${products.size}</strong></div>
    <div class="kpi">تعداد پاسخ‌های خودکار<strong>$totalAutoReplyHits (${activeRulesCount} قانون فعال)</strong></div>
    <div class="kpi">لینک‌های پرداخت<strong>${paymentLinks.size} ($paidLinksCount پرداخت‌شده)</strong></div>
    <div class="kpi">کمپین‌های پیام انبوه<strong>${broadcasts.size}</strong></div>
  </section>

  <h2>کاتالوگ محصولات چرم طبیعی</h2>
  <div class="toolbar">
    <input type="search" id="searchBox" placeholder="جستجو در نام محصول، نوع چرم یا رنگ..." oninput="filterProducts()" />
  </div>
  <section class="grid" id="productGrid">
    $productCards
  </section>

  <h2>قوانین و آمار پاسخ خودکار</h2>
  <table>
    <thead><tr><th>عنوان قانون</th><th>کلمات کلیدی</th><th>دسته</th><th>وضعیت</th><th>تعداد اجرا</th></tr></thead>
    <tbody>$ruleRows</tbody>
  </table>

  <h2>لینک‌های پرداخت و فاکتورها</h2>
  <table>
    <thead><tr><th>عنوان</th><th>مشتری</th><th>مبلغ</th><th>درگاه</th><th>وضعیت</th></tr></thead>
    <tbody>$paymentRows</tbody>
  </table>

  <script>
    function filterProducts() {
      var q = document.getElementById('searchBox').value.trim().toLowerCase();
      document.querySelectorAll('.product-item').forEach(function(el) {
        var hay = (el.getAttribute('data-search') || '').toLowerCase();
        el.style.display = hay.indexOf(q) !== -1 ? '' : 'none';
      });
    }
  </script>
</body>
</html>
        """.trimIndent()
    }
}
