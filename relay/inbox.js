'use strict';
const {randomBytes} = require('node:crypto');
const page = require('node:fs').readFileSync(require('node:path').join(__dirname,'inbox.html'));
exports.inbox = (clock=Date.now) => {
  let active, expiry;
  return {
    page,
    issue() {
      active = randomBytes(32).toString('hex');
      expiry = clock()+600000;
      return active;
    },
    take(code,text) {
      if (!active || clock()>=expiry || active!==code || typeof text!=='string') return null;
      text = text.replace(/[\u0000-\u001f\u202a-\u202e\u2066-\u2069]/g,' ').trim();
      if (!text || text.length>600) return null;
      active = undefined;
      return {action:'guest_request',code,text};
    }
  };
};
