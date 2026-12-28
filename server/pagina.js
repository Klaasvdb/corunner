const $ = id => document.getElementById(id);
const li = (links, rechts) => { const l = document.createElement('li'); for (const x of [links, rechts]) { const s = document.createElement('span'); s.append(x); l.append(s); } return l; };
const dag = ms => new Date(ms).toLocaleDateString('nl-BE', { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' });
const km = m => (m / 1000).toLocaleString('nl-BE', { minimumFractionDigits: 1, maximumFractionDigits: 1 }) + ' km';

async function laad() {
  const r = await fetch('/api/overzicht');
  if (!r.ok) { $('wie').textContent = 'Laden lukt niet. Herlaad de pagina om opnieuw aan te melden.'; return; }
  const d = await r.json();
  $('wie').textContent = 'Aangemeld als ' + d.wie;
  $('toestellen').replaceChildren(...(d.toestellen.length ? d.toestellen.map(t => {
    const b = document.createElement('button');
    b.className = 'stil'; b.textContent = 'Ontkoppel';
    b.onclick = async () => { if (confirm(t.naam + ' ontkoppelen? Je gegevens blijven hier en op de gsm staan.')) { await fetch('/api/toestel/' + t.id, { method: 'DELETE', headers: { 'Content-Type': 'application/json' } }); laad(); } };
    return li(t.naam + (t.laatst ? ', laatst ' + dag(t.laatst * 1000) : ', nog niet gesynchroniseerd'), b);
  }) : [li('Nog geen gsm gekoppeld', '')]));
  $('som').textContent = d.trainingen.length + ' trainingen, samen ' + km(d.trainingen.reduce((a, t) => a + (t.distanceM || 0), 0)) + ', en ' + d.routes + ' routes';
  $('trainingen').replaceChildren(...d.trainingen.slice(0, 100).map(t => li(dag(t.start), Math.round(t.activeMs / 60000) + ' min · ' + km(t.distanceM) + (t.avgHr ? ' · ' + t.avgHr + ' bpm' : ''))));
}

$('koppel').onsubmit = async e => {
  e.preventDefault();
  $('antwoord').textContent = 'Even kijken…';
  try {
    const r = await fetch('/api/koppel/bevestig', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ code: $('code').value, naam: $('naam').value }) });
    const d = await r.json();
    $('antwoord').textContent = r.ok ? 'Gelukt. Je gsm neemt het nu over.' : 'Dat lukt niet: ' + d.fout + '.';
    if (r.ok) { $('code').value = ''; laad(); }
  } catch { $('antwoord').textContent = 'De server antwoordt niet. Probeer het opnieuw.'; }
};
laad();
