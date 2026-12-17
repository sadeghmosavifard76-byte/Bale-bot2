// ذخیره و خواندن محصولاتی که مدیرها در بله ثبت می‌کنند (از طریق تابع امن shop-products)
const config = require('./config');

const FIELDS = ['name', 'category', 'price', 'colors', 'sizes', 'stock', 'description'];
let cache = { rows: [], at: 0 };

const enabled = () => config.productsUrl.startsWith('https://') && Boolean(config.syncKey);

async function request(options = {}) {
  const res = await fetch(config.productsUrl, {
    ...options,
    headers: { 'Content-Type': 'application/json', 'x-sync-key': config.syncKey },
    signal: AbortSignal.timeout(15000),
  });
  const raw = await res.text();
  if (!res.ok) throw new Error(`Products ${res.status}: ${raw.slice(0, 150)}`);
  return raw ? JSON.parse(raw) : null;
}

async function list(force = false) {
  if (!enabled()) return [];
  if (!force && Date.now() - cache.at < 120000) return cache.rows;
  cache = { rows: await request(), at: Date.now() };
  return cache.rows;
}

async function add(product, adminId, source) {
  const saved = await request({ method: 'POST', body: JSON.stringify({ action: 'add', product, created_by: adminId, source }) });
  cache.at = 0;
  return saved[0];
}

async function remove(id) {
  if (!Number.isInteger(id)) throw new Error('bad id');
  await request({ method: 'POST', body: JSON.stringify({ action: 'remove', id }) });
  cache.at = 0;
}

const line = (label, v) => (v ? ` | ${label}: ${v}` : '');
const format = p => `${p.name}${line('قیمت', p.price)}${line('موجودی', p.stock)}${line('رنگ', p.colors)}${line('سایز', p.sizes)}${line('دسته', p.category)}${line('توضیح', p.description)}`;

async function productsText() {
  try {
    const rows = await list();
    return rows.length ? `محصولات ثبت‌شده در بله:\n${rows.map(p => `- ${format(p)}`).join('\n')}`.slice(0, 20000) : '';
  } catch (e) { return ''; }
}

module.exports = { enabled, list, add, remove, format, productsText, FIELDS };
