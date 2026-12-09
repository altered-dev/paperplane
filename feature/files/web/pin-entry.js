'use strict';
function usesDesktopIPadAgent() {
  return navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1;
}

function readPairingInvitation() {
  const invite = new URLSearchParams(location.hash.slice(1)).get('invite');
  if (invite) history.replaceState(null, '', location.pathname + location.search);
  return invite || undefined;
}

function bindPinEntry($) {
  const digits = Array.from($('digits').querySelectorAll('input'));

  function pinValue() {
    return digits.map(input => input.value).join('');
  }
  function pinFeedback(error = '') {
    $('pin-error').textContent = error;
    for (const input of digits) input.setAttribute('aria-invalid', String(Boolean(error)));
    $('join').querySelector('button').disabled = !digits.every(input => /^[0-9]$/.test(input.value));
  }
  function clearPin(error = '') {
    digits.forEach(input => { input.value = ''; });
    pinFeedback(error);
  }
  function enterDigits(index, text) {
    const value = text.normalize('NFKC').replace(/[^0-9]/g,'').slice(0,4);
    if (!value) {
      digits[index].value = '';
    } else {
      // Autofill and full-code paste may arrive in any cell.
      const start = value.length === 4 ? 0 : index;
      for (let i=0; i<value.length && start+i<digits.length; i++) digits[start+i].value = value[i];
      digits[Math.min(start+value.length,digits.length-1)].focus();
    }
    pinFeedback();
  }
  function eraseDigit(index) {
    const target = digits[index].value ? index : Math.max(0,index-1);
    digits[target].value = '';
    digits[Math.max(0,index-1)].focus();
    pinFeedback();
  }
  digits.forEach((input,index) => {
    input.onfocus = input.onclick = () => input.select();
    input.onkeydown = event => {
      if (event.key === 'Backspace') { event.preventDefault(); eraseDigit(index); }
      if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
        event.preventDefault();
        digits[Math.min(3,Math.max(0,index+(event.key === 'ArrowLeft' ? -1 : 1)))].focus();
      }
    };
    input.onbeforeinput = event => {
      if (event.inputType === 'deleteContentBackward' && event.cancelable) {
        event.preventDefault(); eraseDigit(index);
      }
      if (event.inputType === 'insertText' && event.data && !/[0-9]/.test(event.data.normalize('NFKC'))) event.preventDefault();
    };
    input.oninput = event => {
      if (!input.value && event.inputType === 'deleteContentBackward') {
        digits[Math.max(0,index-1)].focus(); pinFeedback();
      } else {
        const typed = event.inputType === 'insertText' && event.data?.length === 1;
        enterDigits(index, typed ? event.data : input.value);
      }
    };
    input.onpaste = event => {
      if (event.clipboardData) {
        event.preventDefault();
        enterDigits(index,event.clipboardData.getData('text'));
      }
    };
  });
  return {pinValue, clearPin};
}
