package br.controle.stream;

import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

/** Campo invisível que recebe o teclado do celular e repassa o que for digitado ao PC. */
public class CampoTeclado extends View {
    public interface Saida {
        void texto(String s);
        void apagar();
    }

    private final Saida saida;

    public CampoTeclado(Context c, Saida saida) {
        super(c);
        this.saida = saida;
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo o) {
        // Sem sugestões/autocorreção: cada tecla vai na hora para o PC.
        o.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        o.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_ACTION_NONE;
        return new BaseInputConnection(this, false) {
            private String compondo = "";

            @Override
            public boolean commitText(CharSequence t, int pos) {
                compondo = "";
                if (t != null && t.length() > 0) saida.texto(t.toString());
                return true;
            }

            @Override
            public boolean setComposingText(CharSequence t, int pos) {
                compondo = t == null ? "" : t.toString();
                return true;
            }

            @Override
            public boolean finishComposingText() {
                if (!compondo.isEmpty()) saida.texto(compondo);
                compondo = "";
                return true;
            }

            @Override
            public boolean deleteSurroundingText(int antes, int depois) {
                int n = Math.max(1, Math.min(antes, 20));
                for (int i = 0; i < n; i++) saida.apagar();
                return true;
            }
        };
    }
}
