// همه تنظیمات از متغیرهای محیطی؛ هیچ رمزی در کد نیست.
const env = process.env;
const ids = text => new Set(String(text || '').split(',').map(s => Number(s.trim())).filter(Boolean));

const config = {
  token: env.BALE_TOKEN,
  geminiKey: env.GEMINI_API_KEY,
  geminiBase: (env.GEMINI_BASE_URL || 'https://uivlfxbtrsxwmolgrkjr.supabase.co/functions/v1/Gemini-relay').replace(/\/+$/, ''),
  model: env.GEMINI_MODEL || 'gemini-3.5-flash-lite',
  syncUrl: env.SYNC_URL || '',
  syncKey: env.SYNC_KEY,
  productsUrl: env.PRODUCTS_URL || (env.SYNC_URL || '').replace(/shop-sync\/?$/, 'shop-products'),
  adminIds: ids(env.ADMIN_IDS),
  channelIds: ids(env.CHANNEL_IDS),
  port: Number(env.PORT) || 3000,
  maxInput: 1000,
  maxIntake: 4000,
  maxPerMinute: 8,
  historyTurns: 10,
  maxChats: 500,
};

config.redact = text => [config.token, config.geminiKey, config.syncKey]
  .filter(Boolean)
  .reduce((out, secret) => out.split(secret).join('***'), String(text));

module.exports = config;
