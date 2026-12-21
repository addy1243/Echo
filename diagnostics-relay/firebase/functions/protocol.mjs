import sources, { devices } from './sources.mjs';

const areas = new Set('PLAYBACK DOWNLOAD ACCOUNT SYNC CONNECTED UPDATE SEARCH LIBRARY IMPORT CANVAS UI CRASH'.split(' '));
const steps = new Set(`START FOREGROUND BACKGROUND SCREEN_OFF SCREEN_ON WIFI CELLULAR OFFLINE ONLINE PLAY PAUSE
SEEK BUFFERING RETRY READY ENDED DOWNLOAD LOGIN SYNC CONNECT UPDATE SEARCH IMPORT ERROR`.split(/\s+/));
const types = new Set(`Unknown PlaybackException IOException SocketTimeoutException UnknownHostException
ConnectException SocketException SSLException FileNotFoundException SecurityException IllegalStateException
IllegalArgumentException NullPointerException IndexOutOfBoundsException ArithmeticException OutOfMemoryError
StackOverflowError RuntimeException Exception Error TimeoutException ClassCastException UnsupportedOperationException
InvalidResponseCodeException SourceResolutionException YouTubeRequestException SQLException JSONException`.split(/\s+/));

function list(value, max, allowed) {
  const parts = value.split(',');
  return parts.length <= max && parts.every(allowed);
}

function frame(value) {
  const parts = value.split(':');
  return parts.length === 2 && sources.has(parts[0]) && /^\d{1,5}$/.test(parts[1]);
}

export function parse(text) {
  if (text.length > 1024 || /[^ -~]/.test(text)) return null;
  const fields = text.split('|');
  const [schema, platform, version, os, area, code, status, errors, frames, events] = fields;
  let device = '';
  if (schema === '2') {
    const [maker, model, ram, battery] = fields.slice(10);
    if (platform !== 'android' || fields.length !== 14 || !devices.has(`${maker}|${model}`) ||
        !['UNDER_4_GIB', '4_TO_8_GIB', '8_PLUS_GIB', 'UNKNOWN'].includes(ram) ||
        !['EXEMPT', 'NOT_EXEMPT', 'UNKNOWN'].includes(battery)) return null;
    device = `\nDevice: ${maker} ${model}  RAM: ${ram}  Battery optimization: ${battery}`;
  } else if (schema !== '1' || fields.length !== 10) return null;
  if (!['android', 'windows'].includes(platform) ||
      !/^\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(version) || !/^\d{1,3}$/.test(os) ||
      !areas.has(area) || !/^-?\d{1,5}$/.test(code) || !/^(0|[1-5]\d\d)$/.test(status) ||
      !list(errors, 3, type => types.has(type)) || !(frames === '-' || list(frames, 5, frame)) ||
      !list(events, 16, step => steps.has(step))) return null;
  // Reserved synthetic fixtures get a fixed label, never a user-supplied message.
  const label = platform === 'android' && version === '0.0.0' && /^-9000[1-3]$/.test(code)
    ? 'Stage build - synthetic test only\n' : '';
  return {
    signature: `${platform} ${area} ${errors.split(',')[0]}`,
    example: `${label}Echo ${version} / ${platform} ${os}\nArea: ${area}  Code: ${code}  HTTP: ${status}\n` +
      `Types: ${errors}\nLocations: ${frames}\nSteps: ${events}${device}`
  };
}

export function contexts(example, prior) {
  return [...new Set([example, ...(prior ? prior.split('\n\n') : [])])].slice(0, 5).join('\n\n');
}

export async function github(token, row) {
  return (await githubResult(token, row)).number;
}

export async function githubResult(token, {signature, example, issue, hits}) {
  if (!token || (issue !== null && (!Number.isSafeInteger(issue) || issue <= 0))) return {outcome:'configuration'};
  const payload = { body: `Unverified anonymous reports: ${hits}\n\nRecent distinct reports (newest first):\n\`\`\`text\n${example}\n\`\`\`` };
  if (!issue) payload.title = '[Diagnostics] ' + signature;
  let response;
  try {
    const url = 'https://api.github.com/repos/addy1243/Echo/issues' + (issue ? `/${issue}` : '');
    response = await fetch(url, {
      method: issue ? 'PATCH' : 'POST', redirect: 'error', signal: AbortSignal.timeout(5000),
      headers: { Authorization: 'Bearer ' + token, 'User-Agent': 'Echo-diagnostics',
        'Content-Type': 'application/json', Accept: 'application/vnd.github+json' },
      body: JSON.stringify(payload)
    });
    if (response.status !== (issue ? 200 : 201)) return {outcome:`http_${response.status}`};
    const number = (await response.json()).number;
    if (Number.isSafeInteger(number) && number > 0 && (!issue || issue === number)) return {number, outcome:'published'};
  } catch (error) {
    if (error?.name === 'TimeoutError') return {outcome:'timeout'};
    if (!response) return {outcome:'transport'};
  }
  return {outcome:'invalid_response'};
}
