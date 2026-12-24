// A fila da tradução automática. A frase nova só sai daqui quando está traduzida: a fila fica guardada no
// computador e tenta de novo sozinha se a internet cair, se a OpenAI recusar por excesso de pedidos, se a
// resposta vier errada ou se o app fechar no meio. O Android tem as mesmas regras em GptJobs.java.

/** Espera antes de cada nova tentativa; depois da última, repete ela. */
export const WAITS = [5_000, 30_000, 120_000, 600_000];
/** Respostas erradas que a mesma frase aguenta (falta de internet não conta). */
export const MAX_TRIES = 4;

export class AutoQueue {
  /**
   * @param {object} o
   * @param {() => Array<[string, number]>} o.load a fila guardada: [id da frase, respostas erradas]
   * @param {(list: Array<[string, number]>) => void} o.save
   * @param {() => boolean} o.ready a automática está ligada, com chave, e nada está sendo traduzido
   * @param {(id: string) => boolean} o.needs a frase ainda existe e não tem tradução
   * @param {(ids: string[]) => Promise<object>} o.run traduz: {error, keyProblem, temporary, cancelled, busy}
   * @param {(ids: string[], r: object | null) => void} o.report null = começou; r.waiting = vai tentar de novo
   */
  constructor(o, later = (fn, ms) => setTimeout(fn, ms), stop = clearTimeout) {
    Object.assign(this, { o, later, stop, running: false, timer: null, misses: 0 });
    this.items = new Map(o.load() || []);
  }

  add(id) {
    this.items.set(id, 0);
    this.save();
    this.kick();
  }

  clear() {
    this.items.clear();
    this.misses = 0;
    this.stop(this.timer);
    this.save();
  }

  save() {
    this.o.save([...this.items]);
  }

  /** Traduz agora o que está esperando (ao abrir o app, ao voltar, com uma frase nova ou uma chave nova). */
  async kick() {
    if (this.running || !this.items.size || !this.o.ready()) return;
    this.stop(this.timer);
    this.prune();
    const ids = [...this.items.keys()];
    if (!ids.length) return;
    this.running = true;
    this.o.report(ids, null);
    let r;
    try {
      r = await this.o.run(ids);
    } catch (e) {
      r = { error: String(e?.message || e) };
    }
    this.running = false;
    if (r.busy) return this.o.report(ids, r);
    const left = ids.filter((id) => this.items.has(id) && this.o.needs(id));
    let gaveUp = 0;
    for (const id of left) {
      const tries = this.items.get(id) + (r.keyProblem || r.temporary ? 0 : 1);
      this.items.set(id, tries);
      if (r.cancelled || tries >= MAX_TRIES) {
        this.items.delete(id);
        gaveUp++;
      }
    }
    this.prune();
    // Só avisa na primeira falha: as outras tentativas são em silêncio
    const first = this.misses === 0;
    const waiting = left.length > gaveUp;
    this.misses = waiting ? this.misses + 1 : 0;
    this.o.report(ids, { ...r, failed: gaveUp, waiting, first });
    if (waiting && !r.keyProblem) this.timer = this.later(() => this.kick(), WAITS[Math.min(this.misses, WAITS.length) - 1]);
    // Frases que chegaram enquanto estas eram traduzidas
    if ([...this.items.keys()].some((id) => !ids.includes(id))) await this.kick();
  }

  /** Tira as que já têm tradução (pelo botão ou pela sincronização) e as apagadas. */
  prune() {
    for (const id of [...this.items.keys()]) if (!this.o.needs(id)) this.items.delete(id);
    this.save();
  }
}
