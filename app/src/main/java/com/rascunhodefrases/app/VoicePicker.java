package com.rascunhodefrases.app;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.List;

/** A lista de vozes do ElevenLabs (as da conta e as da biblioteca), nas configurações e no Treino. */
final class VoicePicker {
    /** O que fazer depois: escolheu uma voz (já salva) ou fechou a lista. */
    public interface Listener {
        void picked(ElevenLabs.Voice voice);

        /** A lista fechou; {@code picked}: escolheu uma voz antes. */
        default void closed(boolean picked) {
        }
    }

    private VoicePicker() {
    }

    /** Escolher a voz: as da conta do ElevenLabs ou as da biblioteca (em inglês), com prévia. */
    public static BottomSheetDialog show(Activity a, Listener cb) {
        Prefs prefs = Prefs.get(a);
        PhraseAudio audio = PhraseAudio.get(a);
        BottomSheetDialog sheet = new BottomSheetDialog(a);
        View v = LayoutInflater.from(a).inflate(R.layout.sheet_voice_picker, null);
        sheet.setContentView(v);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        MaterialButtonToggleGroup tabs = v.findViewById(R.id.voiceTabs);
        View searchLayout = v.findViewById(R.id.voiceSearchLayout);
        TextInputEditText search = v.findViewById(R.id.voiceSearch);
        TextView msg = v.findViewById(R.id.voiceMsg);
        RecyclerView list = v.findViewById(R.id.voiceList);
        list.setLayoutManager(new LinearLayoutManager(a));
        boolean[] picked = {false};
        VoiceAdapter adapter = new VoiceAdapter(prefs);
        list.setAdapter(adapter);

        Runnable[] load = new Runnable[1];
        int[] page = {0};
        int[] request = {0};
        load[0] = () -> {
            boolean lib = tabs.getCheckedButtonId() == R.id.tabLibrary;
            int my = ++request[0];
            if (page[0] == 0) {
                adapter.set(new ArrayList<>(), false);
                list.setVisibility(View.GONE);
                msg.setVisibility(View.VISIBLE);
                msg.setText(lib ? "Buscando na biblioteca…" : "Carregando as suas vozes…");
                msg.setTextColor(Ui.color(a, R.color.muted));
            }
            PhraseAudio.Done<ElevenLabs.Page> show = (p, error, keyProblem) -> {
                if (my != request[0] || !sheet.isShowing()) return;
                if (error != null) {
                    list.setVisibility(adapter.getItemCount() > 0 ? View.VISIBLE : View.GONE);
                    msg.setVisibility(View.VISIBLE);
                    msg.setText(error);
                    msg.setTextColor(Ui.color(a, R.color.orange));
                    return;
                }
                List<ElevenLabs.Voice> all = new ArrayList<>(page[0] == 0 ? new ArrayList<>() : adapter.voices);
                all.addAll(p.voices);
                adapter.set(all, p.more);
                boolean empty = all.isEmpty();
                msg.setVisibility(empty ? View.VISIBLE : View.GONE);
                msg.setTextColor(Ui.color(a, R.color.muted));
                msg.setText(lib ? "Nenhuma voz encontrada. Tente outra palavra, em inglês." : "Nenhuma voz na sua conta. Veja a Biblioteca.");
                list.setVisibility(empty ? View.GONE : View.VISIBLE);
            };
            if (lib) {
                String q = search.getText() == null ? "" : search.getText().toString().trim();
                audio.library(q, page[0], show);
            } else {
                audio.voices((voices, error, keyProblem) -> show.done(voices == null ? null : new ElevenLabs.Page(voices, false), error, keyProblem));
            }
        };
        adapter.onMore = () -> {
            page[0]++;
            load[0].run();
        };
        adapter.onPreview = voice -> {
            String tag = "preview:" + voice.id;
            if (audio.isPlaying(tag) || tag.equals(adapter.loadingPreview)) {
                adapter.loadingPreview = null;
                audio.stop();
                adapter.notifyDataSetChanged();
                return;
            }
            audio.preview(voice, new PhraseAudio.PlayListener() {
                @Override
                public void onLoading() {
                    adapter.loadingPreview = tag;
                    adapter.notifyDataSetChanged();
                }

                @Override
                public void onStart() {
                    adapter.loadingPreview = null;
                    adapter.playing = tag;
                    adapter.notifyDataSetChanged();
                }

                @Override
                public void onStop() {
                    if (tag.equals(adapter.playing)) adapter.playing = null;
                    adapter.notifyDataSetChanged();
                }

                @Override
                public void onError(String error) {
                    adapter.loadingPreview = null;
                    adapter.playing = null;
                    adapter.notifyDataSetChanged();
                    Ui.pill(a, error, R.drawable.ic_speaker);
                }
            });
        };
        adapter.onPick = voice -> {
            if (adapter.picking) return;
            adapter.picking = true;
            audio.stop();
            msg.setVisibility(View.VISIBLE);
            msg.setTextColor(Ui.color(a, R.color.blue));
            msg.setText(voice.fromLibrary() && !voice.added ? "Adicionando " + voice.name + " à sua conta…" : "Escolhendo " + voice.name + "…");
            audio.pick(voice, (id, error, keyProblem) -> {
                adapter.picking = false;
                if (error != null) {
                    if (!sheet.isShowing()) return;
                    msg.setTextColor(Ui.color(a, R.color.orange));
                    msg.setText(error);
                    return;
                }
                picked[0] = true;
                sheet.dismiss();
                cb.picked(voice);
            });
        };
        tabs.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            boolean lib = id == R.id.tabLibrary;
            searchLayout.setVisibility(lib ? View.VISIBLE : View.GONE);
            audio.stop();
            page[0] = 0;
            load[0].run();
        });
        search.setOnEditorActionListener((tv, action, ev) -> {
            page[0] = 0;
            load[0].run();
            android.view.inputmethod.InputMethodManager imm = a.getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
            return true;
        });
        sheet.setOnDismissListener(x -> {
            request[0]++;
            audio.stop();
            cb.closed(picked[0]);
        });
        sheet.show();
        load[0].run();
        return sheet;
    }

    /** Lista de vozes: ▶ prévia, nome e descrição; o ✓ marca a voz escolhida. */
    private static final class VoiceAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        final Prefs prefs;
        final List<ElevenLabs.Voice> voices = new ArrayList<>();
        boolean more, picking;
        String playing, loadingPreview;
        Runnable onMore;
        java.util.function.Consumer<ElevenLabs.Voice> onPreview, onPick;

        VoiceAdapter(Prefs prefs) {
            this.prefs = prefs;
        }

        void set(List<ElevenLabs.Voice> v, boolean more) {
            voices.clear();
            voices.addAll(v);
            this.more = more;
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return voices.size() + (more ? 1 : 0);
        }

        @Override
        public int getItemViewType(int pos) {
            return pos < voices.size() ? 0 : 1;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            if (type == 1) {
                MaterialButton more = new MaterialButton(parent.getContext(), null, com.google.android.material.R.attr.borderlessButtonStyle);
                more.setText("Mostrar mais");
                more.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                return new RecyclerView.ViewHolder(more) {
                };
            }
            return new RecyclerView.ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_voice, parent, false)) {
            };
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder h, int pos) {
            if (pos >= voices.size()) {
                h.itemView.setOnClickListener(x -> {
                    more = false;
                    notifyDataSetChanged();
                    onMore.run();
                });
                return;
            }
            ElevenLabs.Voice voice = voices.get(pos);
            View row = h.itemView;
            ((TextView) row.findViewById(R.id.voiceName)).setText(voice.name);
            TextView info = row.findViewById(R.id.voiceInfo);
            info.setText(voice.info);
            info.setVisibility(voice.info.isEmpty() ? View.GONE : View.VISIBLE);
            String tag = "preview:" + voice.id;
            boolean isPlaying = tag.equals(playing);
            boolean loading = tag.equals(loadingPreview);
            ImageButton play = row.findViewById(R.id.voicePlay);
            boolean canPreview = voice.preview != null && !voice.preview.isEmpty();
            play.setVisibility(canPreview ? View.VISIBLE : View.INVISIBLE);
            play.setImageResource(isPlaying || loading ? R.drawable.ic_stop : R.drawable.ic_play);
            play.setAlpha(loading ? 0.5f : 1f);
            play.setContentDescription((isPlaying ? "Parar a prévia de " : "Ouvir a prévia de ") + voice.name);
            play.setOnClickListener(x -> onPreview.accept(voice));
            View pick = row.findViewById(R.id.voicePick);
            pick.setContentDescription("Escolher a voz " + voice.name + (voice.info.isEmpty() ? "" : ", " + voice.info));
            pick.setOnClickListener(x -> onPick.accept(voice));
            ImageView check = row.findViewById(R.id.voiceCheck);
            boolean chosen = voice.id.equals(prefs.ttsVoiceId());
            check.setVisibility(chosen ? View.VISIBLE : View.INVISIBLE);
        }
    }
}
