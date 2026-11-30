package simulador;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

/**
 * Simulador de escalonamento com 2 nucleos - versao de console.
 *
 * ESTRATEGIA: SJF com prioridade, envelhecimento e afinidade.
 *   escore = tempoRestante + 2,0 * postoPrioridade - 0,25 * esperaNaFilaDeProntos
 *            - 1,0 (se o processo ja rodou neste nucleo)
 *   Menor escore e executado primeiro.
 *   Desempate: menor tempo restante, chegada mais antiga, menor numero do id.
 *   Distribuicao: o nucleo com menos tempo ocupado escolhe primeiro.
 *   Quantum = 4: se nao terminou, o processo volta para a fila de prontos.
 */
public class Main {

    // ------------------------- PARAMETROS (altere aqui) -------------------------
    static final int QUANTUM = 4;
    static int DURACAO = 100000;      // duracao da geracao de processos
    static int MIN_EXEC = 2;
    static int MAX_EXEC = 80;
    static int MIN_PRIO = 1;
    static int MAX_PRIO = 5;
    static int LIMITE = 1000000;        // maximo de processos admitidos ao mesmo tempo
    static long SEMENTE = 42;
    static boolean MENOR_NUMERO_MAIOR_PRIORIDADE = true;

    static boolean MOSTRAR_PASSO_A_PASSO = true;   // false = so resultados
    static String PERFIL_DETALHADO = "burst";   // light, moderate, heavy ou burst
    static final String[] PERFIS = {"light", "moderate", "heavy", "burst"};
    // ----------------------------------------------------------------------------

    static class Tarefa {
        ProcessGenerator.Process p;
        int prontoDesde;
        int fim;
        int ultimoCore = -1;

        Tarefa(ProcessGenerator.Process p) {
            this.p = p;
        }

        int numero() {
            return Integer.parseInt(p.id.substring(1));
        }
    }

    // ------------------------------ escalonador ------------------------------

    static double escore(Tarefa t, int core, int clock) {
        int posto = MENOR_NUMERO_MAIOR_PRIORIDADE
                ? t.p.priority - MIN_PRIO
                : MAX_PRIO - t.p.priority;
        double s = t.p.remainingTime + 2.0 * posto - 0.25 * (clock - t.prontoDesde);
        if (t.ultimoCore == core) s -= 1.0;
        return s;
    }

    // desempate: true se a for melhor que b
    static boolean desempate(Tarefa a, Tarefa b) {
        if (a.p.remainingTime != b.p.remainingTime) return a.p.remainingTime < b.p.remainingTime;
        if (a.p.arrivalTime != b.p.arrivalTime) return a.p.arrivalTime < b.p.arrivalTime;
        return a.numero() < b.numero();
    }

    static Tarefa escolher(List<Tarefa> prontos, int core, int clock) {
        Tarefa melhor = null;
        double melhorEscore = 0;
        for (Tarefa t : prontos) {
            double s = escore(t, core, clock);
            if (melhor == null || s < melhorEscore - 1e-9
                    || (Math.abs(s - melhorEscore) <= 1e-9 && desempate(t, melhor))) {
                melhor = t;
                melhorEscore = s;
            }
        }
        return melhor;
    }

    // ------------------------------ simulacao ------------------------------

    static String nomes(List<Tarefa> lista) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < lista.size(); i++) {
            Tarefa t = lista.get(i);
            if (i > 0) sb.append(", ");
            sb.append(t.p.id).append("(").append(t.p.remainingTime).append(")");
        }
        return sb.append("]").toString();
    }

    static String ids(List<Tarefa> lista) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < lista.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(lista.get(i).p.id);
        }
        return sb.append("]").toString();
    }

    static String cpuTexto(Tarefa t) {
        return t == null ? "ociosa" : t.p.id + " (restam " + t.p.remainingTime + ")";
    }

    /** Roda a simulacao de um perfil e devolve os indicadores. */
    static String[] simular(String perfil, boolean detalhe) {
        ProcessGenerator gerador = new ProcessGenerator(
                DURACAO, MIN_EXEC, MAX_EXEC, MIN_PRIO, MAX_PRIO, perfil, SEMENTE);

        LinkedList<Tarefa> externa = new LinkedList<>();
        LinkedList<Tarefa> prontos = new LinkedList<>();
        List<Tarefa> finalizados = new ArrayList<>();
        Tarefa[] cpu = new Tarefa[2];
        int[] quantumUsado = new int[2];
        int[] ocupado = new int[2];
        List<List<String>> linha = new ArrayList<>();
        linha.add(new ArrayList<String>());
        linha.add(new ArrayList<String>());
        // corte: true na celula em que o processo sai da CPU (fim de quantum ou termino)
        List<List<Boolean>> corte = new ArrayList<>();
        corte.add(new ArrayList<Boolean>());
        corte.add(new ArrayList<Boolean>());

        int clock = 0, gerados = 0, admitidos = 0;

        if (detalhe) {
            System.out.println("==================================================");
            System.out.println(" PERFIL: " + perfil + " | semente " + SEMENTE
                    + " | duracao " + DURACAO + " | limite " + LIMITE);
            System.out.println("==================================================");
        }

        while (!(clock >= DURACAO && externa.isEmpty() && prontos.isEmpty()
                && cpu[0] == null && cpu[1] == null)) {

            StringBuilder eventos = new StringBuilder();

            // 1) chegadas -> fila externa
            for (ProcessGenerator.Process p : gerador.generateAt(clock)) {
                externa.add(new Tarefa(p));
                gerados++;
                eventos.append(" chegou ").append(p.id).append("(exec ").append(p.executionTime)
                        .append(", prio ").append(p.priority).append(");");
            }

            // 2) admissao respeitando o limite
            while (!externa.isEmpty()) {
                int noSistema = prontos.size() + (cpu[0] != null ? 1 : 0) + (cpu[1] != null ? 1 : 0);
                if (noSistema >= LIMITE) break;
                Tarefa t = externa.poll();
                t.prontoDesde = clock;
                prontos.add(t);
                admitidos++;
                eventos.append(" admitido ").append(t.p.id).append(";");
            }

            // 3) despacho: o nucleo menos usado escolhe primeiro
            int[] ordem = ocupado[0] <= ocupado[1] ? new int[] {0, 1} : new int[] {1, 0};
            for (int c : ordem) {
                if (cpu[c] == null) {
                    Tarefa t = escolher(prontos, c, clock);
                    if (t != null) {
                        prontos.remove(t);
                        cpu[c] = t;
                        quantumUsado[c] = 0;
                        t.ultimoCore = c;
                        eventos.append(" ").append(t.p.id).append(" -> CPU").append(c + 1).append(";");
                    }
                }
            }

            if (detalhe && MOSTRAR_PASSO_A_PASSO) {
                System.out.println("t=" + clock + " | CPU1: " + cpuTexto(cpu[0])
                        + " | CPU2: " + cpuTexto(cpu[1]));
                System.out.println("     externa: " + nomes(externa) + " | prontos: " + nomes(prontos));
                System.out.println("     finalizados (" + finalizados.size() + "): " + ids(finalizados));
                if (eventos.length() > 0) System.out.println("    eventos:" + eventos);
            }

            // 4) executa 1 unidade de tempo nos dois nucleos
            for (int c = 0; c < 2; c++) {
                Tarefa t = cpu[c];
                linha.get(c).add(t == null ? "--" : t.p.id);
                corte.get(c).add(false);
                if (t != null) {
                    t.p.remainingTime--;
                    quantumUsado[c]++;
                    ocupado[c]++;
                }
            }
            clock++;

            // 5) fim de processo ou de quantum
            for (int c = 0; c < 2; c++) {
                Tarefa t = cpu[c];
                if (t == null) continue;
                if (t.p.remainingTime <= 0) {
                    t.fim = clock;
                    finalizados.add(t);
                    cpu[c] = null;
                    corte.get(c).set(clock - 1, true);
                    if (detalhe && MOSTRAR_PASSO_A_PASSO)
                        System.out.println("     >> " + t.p.id + " FINALIZADO ao fim do tick " + (clock - 1)
                                + " (t=" + clock + ", CPU" + (c + 1) + " liberada)");
                } else if (quantumUsado[c] >= QUANTUM) {
                    t.prontoDesde = clock;
                    prontos.add(t);
                    cpu[c] = null;
                    corte.get(c).set(clock - 1, true);
                    if (detalhe && MOSTRAR_PASSO_A_PASSO)
                        System.out.println("     >> " + t.p.id + " fim de quantum no tick " + (clock - 1)
                                + ", volta para prontos (restam " + t.p.remainingTime + ")");
                }
            }
        }

        // ---------------- indicadores ----------------
        double somaEspera = 0, somaConclusao = 0;
        int esperaMax = 0;
        String idEsperaMax = "-";
        for (Tarefa t : finalizados) {
            int conclusao = t.fim - t.p.arrivalTime;
            int espera = conclusao - t.p.executionTime;
            somaConclusao += conclusao;
            somaEspera += espera;
            if (espera > esperaMax) {
                esperaMax = espera;
                idEsperaMax = t.p.id;
            }
        }
        int n = finalizados.size();
        double esperaMedia = n == 0 ? 0 : somaEspera / n;
        double conclusaoMedia = n == 0 ? 0 : somaConclusao / n;
        double util1 = 100.0 * ocupado[0] / clock;
        double util2 = 100.0 * ocupado[1] / clock;
        int posGeracao = Math.max(0, clock - DURACAO);

        if (detalhe) {
            System.out.println();
            System.out.println("--- LINHA DO TEMPO (cada coluna = 1 unidade de tempo; | = processo sai da CPU: fim de quantum ou termino) ---");
            for (int ini = 0; ini < clock; ini += 20) {
                int fimBloco = Math.min(ini + 20, clock);
                StringBuilder cab = new StringBuilder("tempo " + String.format("%4d", ini) + ": ");
                StringBuilder l1 = new StringBuilder("CPU 1     : ");
                StringBuilder l2 = new StringBuilder("CPU 2     : ");
                for (int t = ini; t < fimBloco; t++) {
                    cab.append(String.format("%-4d", t)).append(" ");
                    l1.append(String.format("%-4s", linha.get(0).get(t)))
                            .append(corte.get(0).get(t) ? "|" : " ");
                    l2.append(String.format("%-4s", linha.get(1).get(t)))
                            .append(corte.get(1).get(t) ? "|" : " ");
                }
                System.out.println(cab);
                System.out.println(l1);
                System.out.println(l2);
                System.out.println();
            }

            System.out.println("--- INDICADORES DE DESEMPENHO (" + perfil + ") ---");
            System.out.println("Processos gerados ................ " + gerados);
            System.out.println("Processos admitidos .............. " + admitidos);
            System.out.println("Processos finalizados ............ " + n);
            System.out.println("Aguardando admissao (no fim) ..... " + externa.size());
            System.out.printf("Tempo medio de espera ............ %.2f%n", esperaMedia);
            System.out.println("Tempo maximo de espera ........... " + esperaMax + " (" + idEsperaMax + ")");
            System.out.printf("Tempo medio de conclusao ......... %.2f%n", conclusaoMedia);
            System.out.printf("Utilizacao CPU 1 ................. %.1f%%%n", util1);
            System.out.printf("Utilizacao CPU 2 ................. %.1f%%%n", util2);
            System.out.println("Tempo para concluir apos geracao . " + posGeracao
                    + " (geracao encerrou em t=" + DURACAO + ", tudo terminou em t=" + clock + ")");
            System.out.println();
        }

        return new String[] {perfil, String.valueOf(gerados), String.valueOf(admitidos),
                String.valueOf(n), String.format("%.2f", esperaMedia), String.valueOf(esperaMax),
                String.format("%.2f", conclusaoMedia),
                String.format("%.1f%%", util1), String.format("%.1f%%", util2),
                String.valueOf(posGeracao), String.valueOf(clock)};
    }

    public static void main(String[] args) {
        // 1) execucao detalhada de um perfil
        simular(PERFIL_DETALHADO, true);

        // 2) comparacao dos 4 cenarios
        System.out.println("==================================================");
        System.out.println(" COMPARACAO DOS CENARIOS (semente " + SEMENTE + ")");
        System.out.println("==================================================");
        System.out.printf("%-10s %7s %9s %11s %8s %9s %10s %8s %8s %10s %7s%n",
                "perfil", "gerados", "admitidos", "finalizados", "espera", "esperaMax", "conclusao",
                "CPU1", "CPU2", "posGeracao", "total");
        for (String perfil : PERFIS) {
            String[] r = simular(perfil, false);
            System.out.printf("%-10s %7s %9s %11s %8s %9s %10s %8s %8s %10s %7s%n",
                    r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], r[8], r[9], r[10]);
        }
    }
}