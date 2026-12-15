// Puente con Jueves (Java). Si se abre fuera de la app, no hace nada.
var J = {
  vibrate: function (ms) { try { Jueves.vibrate(ms || 18); } catch (e) {} },
  copy: function (t) { try { Jueves.copy(t); } catch (e) {} },
  say: function (t) { try { Jueves.say(t); } catch (e) {} },
  note: function (t) { try { Jueves.note(t); } catch (e) {} },
  money: function (n) {
    var s = Math.round(n).toString(), out = '';
    while (s.length > 3) { out = '.' + s.slice(-3) + out; s = s.slice(0, -3); }
    return '$' + s + out;
  }
};
document.addEventListener('click', function (e) {
  var t = e.target.closest ? e.target.closest('.btn,.pill,.step') : null;
  if (t) J.vibrate(12);
});
