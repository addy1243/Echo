import { mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

// Test-only prototype: these generated rules are not deployed or production-ready.
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const dir = mkdtempSync(path.join(tmpdir(), 'echo-deletion-fence-'));
const original = readFileSync(path.join(root, 'firebase/firestore.rules'), 'utf8');
const marker = '    match /users/{uid}/sync/library-v1 {';
for (const needle of [marker, 'owner(uid) && validLibrary(uid);', 'allow list, delete: if false;']) {
  if (original.split(needle).length !== 2) throw new Error('Library rules changed; review the spike');
}
const firestore = original.replace(marker, `    match /users/{uid}/control/deletion {
      allow get: if owner(uid);
      allow create: if owner(uid) && request.resource.data.keys().hasOnly(['deleting']) && request.resource.data.deleting == true;
      allow update, delete: if false;
    }
${marker}`)
  .replace('owner(uid) && validLibrary(uid);', 'owner(uid) && !exists(/databases/$(database)/documents/users/$(uid)/control/deletion) && validLibrary(uid);')
  .replace('allow list, delete: if false;', 'allow delete: if owner(uid) && exists(/databases/$(database)/documents/users/$(uid)/control/deletion);\n      allow list: if false;');
if (!firestore.includes('!exists(/databases/$(database)/documents/users/$(uid)/control/deletion) && validLibrary(uid)') || !firestore.includes('allow delete: if owner(uid) && exists(')) throw new Error('Library rules changed; review the spike');
writeFileSync(path.join(dir, 'firestore.rules'), firestore);
// The checked-in Firebase rules contain a trailing comma, which the emulator accepts.
const databaseText = readFileSync(path.join(root, 'firebase/database.rules.json'), 'utf8').replace(/,(?=\s*[}\]])/g, '');
const database = JSON.parse(databaseText);
const uid = database.rules.users.$uid;
const active = "!root.child('users').child($uid).child('deletionFence').exists()";
function guard(node) {
  for (const [key, value] of Object.entries(node)) {
    if (key === '.write') node[key] = `(${value}) && ${active}`;
    else if (value && typeof value === 'object') guard(value);
  }
}
for (const key of ['playback', 'playbackV2']) {
  guard(uid[key]);
  uid[key]['.write'] = "auth != null && auth.uid === $uid && auth.token.email_verified === true && root.child('users').child($uid).child('deletionFence').val() === true && !newData.exists()";
}
uid.deletionFence = { '.read': 'auth != null && auth.uid === $uid', '.write': 'auth != null && auth.uid === $uid && auth.token.email_verified === true && !data.exists() && newData.val() === true' };
writeFileSync(path.join(dir, 'database.rules.json'), JSON.stringify(database));
const firstPort = 20000 + Math.floor(Math.random() * 30000);
writeFileSync(path.join(dir, 'firebase.json'), JSON.stringify({ database: { rules: 'database.rules.json' }, firestore: { rules: 'firestore.rules' }, emulators: { database: { host: '127.0.0.1', port: firstPort }, firestore: { host: '127.0.0.1', port: firstPort + 1 }, hub: { host: '127.0.0.1', port: firstPort + 2 }, logging: { host: '127.0.0.1', port: firstPort + 3 }, ui: { enabled: false }, singleProjectMode: true } }));
console.log(dir);
