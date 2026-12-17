// دریافت محصول از مدیرها: متن/فوروارد ← استخراج با هوش مصنوعی ← پیش‌نمایش ← تأیید
const config = require('./config');
const bale = require('./bale');
const store = require('./store');
const { extract } = require('./gemini');

const pending = new Map(); // کد -> { admin, product, source, expires }
let counter = 0;

const isAdmin = id => config.adminIds.has(id);
const isForward = m => Boolean(m.forward_date || m.forward_from || m.forward_from_chat);
const PREFIX = /^(افزودن|اضافه)\s*[:：]?\s*/;

function intakeText(m) {
  const text = m.text || m.caption || '';
  if (isForward(m) || PREFIX.test(text)) return text.replace(PREFIX, '').trim();
  return '';
}

async function startIntake(adminId, text, source) {
  if (!store.enabled()) return bale.sendMessage(adminId, 'ذخیره‌سازی محصول هنوز تنظیم نشده است (SYNC_URL و SYNC_KEY).');
  let product;
  try { product = await extract(text.slice(0, config.maxIntake)); }
  catch (e) { return bale.sendMessage(adminId, 'متن را نتوانستم بخوانم. دوباره بفرستید.'); }
  if (!product.name) return bale.sendMessage(adminId, 'محصولی در این متن پیدا نشد.');
  const code = String(++counter);
  pending.set(code, { admin: adminId, product, source, expires: Date.now() + 30 * 60000 });
  return bale.sendMessage(adminId, `پیش‌نمایش:\n${store.format(product)}\n\nثبت شود؟`, {
    reply_markup: { inline_keyboard: [[{ text: 'تأیید', callback_data: `ok:${code}` }, { text: 'لغو', callback_data: `no:${code}` }]] },
  });
}

async function decide(adminId, code, approve) {
  const item = pending.get(code);
  if (!item || item.admin !== adminId || item.expires < Date.now()) return bale.sendMessage(adminId, 'این درخواست منقضی شده است.');
  pending.delete(code);
  if (!approve) return bale.sendMessage(adminId, 'لغو شد.');
  const saved = await store.add(item.product, adminId, item.source);
  return bale.sendMessage(adminId, `ثبت شد (شمارهٔ ${saved.id}).`);
}

function latestFor(adminId) {
  return [...pending.entries()].reverse().find(([, v]) => v.admin === adminId && v.expires > Date.now())?.[0];
}

// برمی‌گرداند true اگر پیام توسط بخش مدیریت پردازش شد
async function handleAdmin(m) {
  const id = m.from?.id;
  if (!isAdmin(id) || m.chat.type !== 'private') return false;
  const text = (m.text || '').trim();
  if (text === '/products') {
    const rows = await store.list(true);
    await bale.sendMessage(id, rows.length ? rows.slice(0, 30).map(p => `${p.id}. ${store.format(p)}`).join('\n') : 'محصولی ثبت نشده است.');
    return true;
  }
  const rm = text.match(/^\/remove\s+(\d+)$/);
  if (rm) { await store.remove(Number(rm[1])); await bale.sendMessage(id, 'حذف شد.'); return true; }
  if (text === '/help') {
    await bale.sendMessage(id, 'افزودن محصول: پیام را فوروارد کنید یا بنویسید «افزودن: ...»\n/products فهرست\n/remove شماره');
    return true;
  }
  if (/^(تأیید|تایید|بله)$/.test(text) || /^(لغو|خیر)$/.test(text)) {
    const code = latestFor(id);
    if (!code) return false;
    await decide(id, code, /^(تأیید|تایید|بله)$/.test(text));
    return true;
  }
  const content = intakeText(m);
  if (!content) return false;
  await startIntake(id, content, isForward(m) ? 'forward' : 'manual');
  return true;
}

// پست‌های کانال‌های مورد تأیید: فقط پیش‌نمایش برای مدیرها فرستاده می‌شود
async function handleChannelPost(post) {
  if (!config.channelIds.has(post.chat.id)) return;
  const text = post.text || post.caption || '';
  if (!text) return;
  for (const adminId of config.adminIds) await startIntake(adminId, text, 'channel');
}

async function handleCallback(cb) {
  const id = cb.from?.id;
  await bale.answerCallback(cb.id).catch(() => {});
  if (!isAdmin(id)) return;
  const [action, code] = String(cb.data || '').split(':');
  if (action === 'ok' || action === 'no') await decide(id, code, action === 'ok');
}

module.exports = { handleAdmin, handleChannelPost, handleCallback, intakeText, isAdmin };
