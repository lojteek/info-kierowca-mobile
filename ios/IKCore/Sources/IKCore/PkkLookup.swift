import Foundation

/// A PKK lookup never changes the signed-in state and never logs the response.
public struct PkkLookup {
    public let profiles: [PkkProfile]
    public let problem: String

    public init(profiles: [PkkProfile] = [], problem: String = "") {
        self.profiles = profiles
        self.problem = problem
    }

    @MainActor
    public static func fetch(_ get: (URL) async -> (Int?, Data)) async -> PkkLookup {
        var (status, data) = await get(Api.pkkProfilesURL)
        // One alternative source on a server error. Never retry an access denial,
        // a rate limit or a valid empty list of reservation profiles.
        if let code = status, code == 404 || (500...599).contains(code), !Task.isCancelled {
            (status, data) = await get(Api.pkkStatusURL)
        }
        guard let status else {
            return PkkLookup(problem: "Brak połączenia z info-kierowca.pl. Spróbuj ponownie lub wpisz PKK ręcznie.")
        }
        switch status {
        case 200:
            let profiles = StaticData.pkkProfiles(data)
            return profiles.isEmpty
                ? PkkLookup(problem: "Nie znaleziono 20-cyfrowego PKK. Sprawdź profil na info-kierowca.pl lub wpisz numer ręcznie.")
                : PkkLookup(profiles: profiles)
        case 401, 403, 300...399:
            return PkkLookup(problem: "Połącz ponownie konto info-kierowca.pl, aby pobrać PKK.")
        case 429:
            return PkkLookup(problem: "Limit zapytań do info-kierowca.pl. Spróbuj później.")
        default:
            return PkkLookup(problem: "Nie udało się pobrać PKK (HTTP \(status)). Spróbuj później lub wpisz numer ręcznie.")
        }
    }
}
