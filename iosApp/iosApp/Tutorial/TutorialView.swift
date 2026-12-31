import SwiftUI

/// Tutoriel de prise en main Future Factory Mobile Slicer.
/// Affiché au premier lancement (zappable avec « Passer »), puis accessible
/// à tout moment depuis Réglages → Aide → Tutoriel de prise en main.
struct TutorialView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var page = 0

    private struct Step {
        let icon: String
        let title: String
        let body: String
    }

    private let steps: [Step] = [
        Step(
            icon: "star.fill",
            title: "Bienvenue dans Future Factory",
            body: "Cette application transforme un modèle 3D en instructions pour ton imprimante : c'est ce qu'on appelle « trancher ». Tout se passe sur ton iPhone ou ton iPad, sans compte et sans envoi sur internet.\n\nCe petit tutoriel te montre l'essentiel en quelques écrans. Tu peux le passer à tout moment, et le retrouver plus tard dans Réglages → Aide."
        ),
        Step(
            icon: "square.and.arrow.down",
            title: "1. Importer un modèle",
            body: "Crée un nouveau projet, puis ajoute ton modèle au format STL, 3MF ou OBJ, depuis l'app Fichiers ou en le partageant vers Future Factory depuis une autre app.\n\nLe modèle apparaît sur le plateau, comme il sera posé sur le plateau de l'imprimante. Tu peux le déplacer, le tourner et changer sa taille au doigt."
        ),
        Step(
            icon: "printer.fill",
            title: "2. Choisir l'imprimante et ses profils",
            body: "Choisis ton imprimante, par exemple la Snapmaker U1, et ses profils : ce sont des réglages tout prêts pour la machine, le filament et la qualité d'impression.\n\nSi on t'a fourni des profils préparés pour ta machine, importe-les avant de trancher pour de vrai : ils contiennent les bons réglages, comme le « z-hop Normal », qui soulève légèrement la buse pendant les déplacements pour éviter qu'elle accroche la pièce."
        ),
        Step(
            icon: "paintpalette.fill",
            title: "3. Les 4 têtes, couleurs et matériaux",
            body: "La Snapmaker U1 a 4 têtes indépendantes : chacune peut porter un filament différent, couleur ou matériau. Assigne un filament à chaque tête dans le plateau des filaments.\n\nPour un modèle en plusieurs couleurs, tu peux donner une couleur à chaque pièce du modèle, ou peindre directement dessus au doigt, zone par zone."
        ),
        Step(
            icon: "slider.horizontal.3",
            title: "4. Les réglages essentiels",
            body: "Quelques réglages comptent plus que les autres :\n\n• Hauteur de couche : plus elle est fine, plus la surface est lisse, mais plus c'est long.\n• Parois : le nombre de contours, qui donne la solidité.\n• Remplissage : la densité de l'intérieur de la pièce.\n• Supports : des échafaudages provisoires sous les parties en surplomb, qu'on retire après l'impression.\n\nEn cas de doute, laisse les valeurs du profil : elles sont faites pour ça."
        ),
        Step(
            icon: "scissors",
            title: "5. Trancher et lire le résultat",
            body: "Quand tout est prêt, lance le tranchage. L'application calcule chaque couche et t'annonce le temps d'impression estimé, les grammes de filament par tête et le nombre de changements d'outil, c'est-à-dire combien de fois l'imprimante changera de tête.\n\nLa « tour de purge » est une petite tour imprimée à côté de ta pièce : elle sert à nettoyer la buse à chaque changement de couleur, pour que les couleurs restent nettes."
        ),
        Step(
            icon: "paperplane.fill",
            title: "6. Exporter le fichier d'impression",
            body: "Le résultat du tranchage est un fichier G-code : la liste des instructions que l'imprimante va suivre. Exporte-le ou partage-le vers ton imprimante ou l'application que tu utilises pour la piloter.\n\nDernier point pratique : si tu as installé Future Factory avec SideStore et un identifiant Apple gratuit, pense à renouveler l'app tous les 7 jours dans SideStore, en un toucher. Tes projets et réglages sont conservés.\n\nBonne impression !"
        ),
    ]

    var body: some View {
        ZStack {
            Theme.background.ignoresSafeArea()
            VStack(spacing: 0) {
                HStack {
                    Spacer()
                    Button("Passer") { dismiss() }
                        .font(.system(size: 16, weight: .medium))
                        .foregroundStyle(Theme.accent)
                        .frame(minHeight: 44)
                }
                .padding(.horizontal, 20)

                TabView(selection: $page) {
                    ForEach(Array(steps.enumerated()), id: \.offset) { index, step in
                        stepView(step)
                            .tag(index)
                    }
                }
                .tabViewStyle(.page(indexDisplayMode: .never))
                .animation(.default, value: page)

                HStack(spacing: 8) {
                    ForEach(steps.indices, id: \.self) { index in
                        Circle()
                            .fill(index == page ? Theme.accentFill : Theme.separator)
                            .frame(width: 8, height: 8)
                    }
                }
                .padding(.vertical, 16)

                HStack(spacing: 12) {
                    if page > 0 {
                        Button {
                            withAnimation { page -= 1 }
                        } label: {
                            Text("Précédent")
                                .font(.system(size: 17, weight: .semibold))
                                .foregroundStyle(Theme.text)
                                .frame(maxWidth: .infinity)
                                .frame(height: 52)
                                .background(Theme.row, in: Capsule())
                        }
                    }
                    Button {
                        if page < steps.count - 1 {
                            withAnimation { page += 1 }
                        } else {
                            dismiss()
                        }
                    } label: {
                        Text(page < steps.count - 1 ? "Suivant" : "C'est parti !")
                            .font(.system(size: 17, weight: .semibold))
                            .foregroundStyle(Theme.onAccent)
                            .frame(maxWidth: .infinity)
                            .frame(height: 52)
                            .background(Theme.accentFill, in: Capsule())
                            .accentGlow()
                    }
                }
                .padding(.horizontal, 20)
                .padding(.bottom, 20)
            }
        }
        .foregroundStyle(Theme.text)
    }

    private func stepView(_ step: Step) -> some View {
        ScrollView {
            VStack(spacing: 20) {
                Image(systemName: step.icon)
                    .font(.system(size: 44, weight: .medium))
                    .foregroundStyle(Theme.accent)
                    .frame(width: 96, height: 96)
                    .background(Theme.row, in: Circle())
                    .padding(.top, 24)
                Text(step.title)
                    .font(Theme.title(24))
                    .multilineTextAlignment(.center)
                Text(step.body)
                    .font(.system(size: 16))
                    .foregroundStyle(Theme.secondary)
                    .lineSpacing(4)
                    .frame(maxWidth: 520)
            }
            .padding(.horizontal, 24)
            .padding(.bottom, 16)
            .frame(maxWidth: .infinity)
        }
    }
}

/// Affiche le tutoriel au tout premier lancement, une seule fois.
/// « Passer » comme la fin du tutoriel marquent l'étape comme vue ;
/// le tutoriel reste accessible depuis Réglages → Aide.
struct TutorialFirstLaunch: ViewModifier {
    @AppStorage("ff.tutorialSeen") private var tutorialSeen = false
    @State private var showing = false

    func body(content: Content) -> some View {
        content
            .onAppear {
                if !tutorialSeen { showing = true }
            }
            .sheet(isPresented: $showing, onDismiss: { tutorialSeen = true }) {
                TutorialView()
                    .interactiveDismissDisabled(false)
            }
    }
}

extension View {
    func tutorialFirstLaunch() -> some View {
        modifier(TutorialFirstLaunch())
    }
}
