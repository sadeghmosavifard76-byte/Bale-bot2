const http = require('http');
const config = require('./config');
const bale = require('./bale');
const { generate } = require('./gemini');
const admin = require('./admin');

const chats = new Map();
const FALLBACK = 'پیام شما رسید. همکار ما به‌زودی پاسخ می‌دهد.';
const log = e => console.error(config.redact(e.message || e));

function chatState(id) {
  const state = chats.get(id) || { history: [], times: [] };
  chats.delete(id);
  chats.set(id, state);
  if (chats.size > config.maxChats) chats.delete(chats.keys().next().value);
  return state;
}

async function handleCustomer(message) {
  if (!message?.text || message.chat.type !== 'private') return;
  const id = message.chat.id;
  if (message.text === '/myid') return bale.sendMessage(id, `شناسهٔ شما: ${message.from?.id}`);
  const state = chatState(id);
  const now = Date.now();
  state.times = state.times.filter(t => now - t < 60000);
  if (state.times.length >= config.maxPerMinute) return;
  state.times.push(now);
  if (message.text.length > config.maxInput) return bale.sendMessage(id, 'پیام خیلی طولانی است. لطفاً کوتاه‌تر بنویسید.');
  const turns = [...state.history, { role: 'user', parts: [{ text: message.text }] }];
  let reply = FALLBACK;
  try {
    reply = await generate(turns);
    state.history = [...turns, { role: 'model', parts: [{ text: reply }] }].slice(-config.historyTurns);
  } catch (e) { log(e); }
  await bale.sendMessage(id, reply);
}

async function handleUpdate(u) {
  if (u.callback_query) return admin.handleCallback(u.callback_query);
  if (u.channel_post) return admin.handleChannelPost(u.channel_post);
  const m = u.message;
  if (!m) return;
  if (await admin.handleAdmin(m)) return;
  return handleCustomer(m);
}

async function main() {
  http.createServer((req, res) => res.end('ok')).listen(config.port);
  if (!config.token || !config.geminiKey) return log('BALE_TOKEN or GEMINI_API_KEY is missing');
  console.log('bot started');
  let offset = 0;
  for (;;) {
    try {
      for (const u of await bale.getUpdates(offset)) {
        offset = u.update_id + 1;
        await handleUpdate(u).catch(log);
      }
    } catch (e) {
      log(e);
      await new Promise(r => setTimeout(r, 5000));
    }
  }
}

if (require.main === module) main();
module.exports = { handleUpdate };
